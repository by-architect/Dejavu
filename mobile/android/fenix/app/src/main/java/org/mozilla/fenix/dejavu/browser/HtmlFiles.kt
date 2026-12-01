/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.engine.DeferredInitialLoads
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.SessionState
import mozilla.components.browser.state.state.externalPackage
import mozilla.components.concept.engine.EngineSession.LoadUrlFlags
import mozilla.components.feature.intent.processing.IntentProcessor
import mozilla.components.feature.session.SessionUseCases
import mozilla.components.feature.tabs.TabsUseCases
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store
import mozilla.components.support.base.log.logger.Logger
import mozilla.components.support.base.utils.MAX_URI_LENGTH
import mozilla.components.support.utils.SafeIntent
import mozilla.components.support.utils.toSafeIntent
import org.mozilla.fenix.HomeActivity
import org.mozilla.fenix.dejavu.SilentlyClosedTabs
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Base64
import mozilla.components.feature.downloads.R as downloadsR

/** The biggest HTML file Dejavu opens: its page, and the saved state of its tab, hold all of it, a third bigger. */
private const val MAX_HTML_FILE_BYTES = 5 * 1024 * 1024

private val HTML_TYPES = setOf("text/html", "application/xhtml+xml")

/** The provider of Dejavu's downloads, the only one of its own whose files it opens. */
private const val DOWNLOADS_PROVIDER = ".feature.downloads.fileprovider"

/** The longest start of a long data: address the browser's state keeps, see [shortDataUrl]. */
private const val MAX_SHORT_DATA_URL = 1024

private val HTML_FILE_LOAD_FLAGS = LoadUrlFlags.select(
    LoadUrlFlags.EXTERNAL,
    LoadUrlFlags.LOAD_FLAGS_FORCE_ALLOW_DATA_URI,
)

/**
 * Opens the HTML files that file managers and other apps open with Dejavu, the pages Dejavu saved too, each in a tab of
 * its own (#311).
 *
 * Gecko reads no files of other apps but PDFs, so the file is read here and its page loaded from a data: address.
 * Loaded as from another app, the page gets an origin of its own that reaches no other page, file or site data. Files
 * of Dejavu's own providers are refused but its downloads: the others share its cache, the web cache with it.
 */
internal class HtmlFileIntentProcessor(
    private val context: Context,
    private val tabsUseCases: TabsUseCases,
    private val sessionUseCases: SessionUseCases,
    private val scope: CoroutineScope,
) : IntentProcessor {
    private val logger = Logger("HtmlFileIntentProcessor")

    override fun process(intent: Intent): Boolean {
        val safeIntent = intent.toSafeIntent()
        val uri = safeIntent.data
            ?.takeIf { safeIntent.action == Intent.ACTION_VIEW && it.scheme == ContentResolver.SCHEME_CONTENT }
        val type = uri?.let { htmlType(intent.type ?: typeOf(it)) } ?: return false
        if (isOpenable(uri)) open(intent, safeIntent, uri, type) else showFailure()
        return true
    }

    /**
     * Opens a tab for the file at once, so the browser shows it as Dejavu comes up, then loads the page once the file
     * is read. The tab loads nothing before, see [DeferredInitialLoads], so no first load replaces the page.
     */
    private fun open(intent: Intent, safeIntent: SafeIntent, uri: Uri, type: String) {
        val tabId = tabsUseCases.addTab(
            url = "data:$type;base64,…",
            startLoading = false,
            source = SessionState.Source.External.ActionView(safeIntent.externalPackage()),
            private = safeIntent.getBooleanExtra(HomeActivity.PRIVATE_BROWSING_MODE, false),
        )
        DeferredInitialLoads.add(tabId)
        intent.putExtra(HomeActivity.OPEN_TO_BROWSER, true)
        scope.launch(Dispatchers.Main) {
            val url = withContext(Dispatchers.IO) { read(uri)?.let { htmlDataUrl(it, type, nameOf(uri)) } }
            if (url != null) {
                sessionUseCases.loadUrl(url, tabId, HTML_FILE_LOAD_FLAGS)
            } else {
                DeferredInitialLoads.remove(tabId)
                SilentlyClosedTabs.add(tabId)
                tabsUseCases.removeTab(tabId)
                showFailure()
            }
        }
    }

    private fun typeOf(uri: Uri): String? = runCatching { context.contentResolver.getType(uri) }.getOrNull()

    /** Whether [uri] is a file of another app, or one of Dejavu's downloads. */
    @Suppress("DEPRECATION")
    private fun isOpenable(uri: Uri): Boolean {
        val authority = uri.authority?.substringAfterLast('@') ?: return false
        val owner = context.packageManager.resolveContentProvider(authority, 0)?.packageName
        return owner != context.packageName || authority == context.packageName + DOWNLOADS_PROVIDER
    }

    /** The file, or `null` when it cannot be read or is bigger than [MAX_HTML_FILE_BYTES]. */
    private fun read(uri: Uri): ByteArray? = try {
        context.contentResolver.openInputStream(uri)?.use { it.readAtMost(MAX_HTML_FILE_BYTES) }
    } catch (e: IOException) {
        logger.warn("Could not read the HTML file", e)
        null
    } catch (e: SecurityException) {
        logger.warn("Not allowed to read the HTML file", e)
        null
    } catch (e: IllegalArgumentException) {
        logger.warn("Could not open the HTML file", e)
        null
    }

    private fun nameOf(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun showFailure() {
        val message = downloadsR.string.mozac_feature_downloads_could_not_open_file
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}

/**
 * Keeps long data: addresses, like the ones of [HtmlFileIntentProcessor]'s pages, short in the browser's state. The
 * address bar, the tab lists, recently closed tabs and sharing take the address from there, and the database of
 * recently closed tabs and sharing with other apps cannot hold megabytes; the page and its history keep the whole
 * address. Goes before all other middleware, so none of them keeps the whole address either.
 */
internal class LongDataUrlMiddleware : Middleware<BrowserState, BrowserAction> {
    override fun invoke(
        store: Store<BrowserState, BrowserAction>,
        next: (BrowserAction) -> Unit,
        action: BrowserAction,
    ) {
        next(shortened(action) ?: action)
    }

    /** [action] with its long data: addresses made short, or `null` when it has none. */
    private fun shortened(action: BrowserAction): BrowserAction? = when (action) {
        is ContentAction.UpdateUrlAction ->
            shortDataUrl(action.url).takeIf { it != action.url }?.let { action.copy(url = it) }
        is ContentAction.UpdateLoadRequestAction ->
            shortDataUrl(action.loadRequest.url).takeIf { it != action.loadRequest.url }
                ?.let { action.copy(loadRequest = action.loadRequest.copy(url = it)) }
        is ContentAction.UpdateHistoryStateAction ->
            action.historyList.map { it.copy(uri = shortDataUrl(it.uri)) }
                .takeIf { it != action.historyList }?.let { action.copy(historyList = it) }
        else -> null
    }
}

/** [type] without its parameters when it is the type of an HTML file Dejavu opens, else `null`. */
internal fun htmlType(type: String?): String? =
    type?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it in HTML_TYPES }

/**
 * The data: address of the HTML file [page] of [type] named [name]. It says UTF-8 when the file reads as UTF-8, else
 * the page's own charset counts. The name only shows in the short address, see [shortDataUrl].
 */
internal fun htmlDataUrl(page: ByteArray, type: String, name: String?): String = buildString {
    append("data:").append(type)
    if (page.isUtf8()) append(";charset=utf-8")
    if (!name.isNullOrBlank()) append(";name=").append(percentEncoded(name))
    append(";base64,").append(Base64.getEncoder().encodeToString(page))
}

/**
 * [url] as the browser's state keeps it: a data: address longer than the address bar takes ends after its type and
 * name, see [LongDataUrlMiddleware]. Any other address is [url] itself.
 */
internal fun shortDataUrl(url: String): String =
    if (url.length > MAX_URI_LENGTH && url.startsWith("data:", ignoreCase = true)) {
        url.substringBefore(',').take(MAX_SHORT_DATA_URL) + ",…"
    } else {
        url
    }

/** All of this stream, or `null` when it is longer than [limit] bytes. */
private fun InputStream.readAtMost(limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = read(buffer)
        if (count < 0) return out.toByteArray()
        if (out.size() + count > limit) return null
        out.write(buffer, 0, count)
    }
}

private fun ByteArray.isUtf8(): Boolean = try {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(this))
    true
} catch (e: CharacterCodingException) {
    false
}

/** [text] percent-encoded but for letters, digits and `-._~`, as a data: address parameter takes it. */
private fun percentEncoded(text: String): String = buildString {
    text.toByteArray(Charsets.UTF_8).forEach { byte ->
        val code = byte.toInt() and 0xFF
        val char = code.toChar()
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~") {
            append(char)
        } else {
            append('%').append(HEX_DIGITS[code shr 4]).append(HEX_DIGITS[code and 0xF])
        }
    }
}

private const val HEX_DIGITS = "0123456789ABCDEF"
