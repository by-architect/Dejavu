/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import mozilla.components.browser.icons.BrowserIcons
import mozilla.components.browser.icons.Icon
import mozilla.components.browser.icons.IconRequest
import mozilla.components.support.base.log.logger.Logger
import org.mozilla.fenix.ext.components
import java.io.IOException

/** What is known of the icon of a page the icon cache had none for, see [MissingIcons]. */
internal sealed interface IconFetch {
    /** Not fetched yet. */
    data object Unknown : IconFetch

    /** Its site is being asked for its icon, or waits for its turn. */
    data object Loading : IconFetch

    /** Its site's icon [icon], now in the icon cache for the page too. */
    data class Found(val icon: IconRequest.Resource) : IconFetch

    /** Its site had no icon that loaded, or could not be reached; it is asked again from [retryAt] on. */
    data class Missing(val retryAt: Long) : IconFetch
}

/**
 * Fetches the icons of pages the icon cache has none for, like those of tabs synced from other devices or imported,
 * which never loaded here, so their icons show before they are opened. Only pages whose icons are on screen are
 * fetched, and a site is asked once for all its pages: [findSiteIcon] loads the icon its front page links to into the
 * icon cache, and [givePage] gives that icon to each of its pages, which keep it after a restart. At most [parallel]
 * sites are asked at a time and the others wait their turn, in the order they were asked for; a site whose icons all
 * left the screen before its turn is not asked. [clock] gives the time in milliseconds, which says when a site without
 * an icon is asked again.
 */
internal class MissingIcons(
    private val findSiteIcon: suspend (frontPage: String) -> IconRequest.Resource?,
    private val givePage: suspend (url: String, icon: IconRequest.Resource) -> Unit,
    parallel: Int = PARALLEL_SITES,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val lock = Any()
    private val turns = Semaphore(parallel)
    private val pages = HashMap<String, MutableState<IconFetch>>()
    private val sites = HashMap<String, Site>()

    /**
     * What is known of the icon of the page at [url], which a composable reading it follows, or `null` for a page whose
     * icon is never fetched: one not on https.
     */
    fun stateOf(url: String): State<IconFetch>? = if (frontPageOf(url) == null) null else pageState(url)

    /**
     * Fetches the icon of the page at [url] from its site into the icon cache, unless it was found already or its site
     * had none a short while ago, and returns once the site answered. Cancelled before the site's turn, as when the
     * icon leaves the screen, the site is not asked, unless other pages still wait for it.
     */
    suspend fun fetch(url: String) {
        val frontPage = frontPageOf(url) ?: return
        val state = pageState(url)
        val site = synchronized(lock) {
            val known = state.value
            if (known is IconFetch.Found || known is IconFetch.Missing && clock() < known.retryAt) return
            state.value = IconFetch.Loading
            siteOf(frontPage).also { it.waiting++ }
        }
        try {
            val answer = site.answer.await()
            if (answer is IconFetch.Found) givePage(url, answer.icon)
            state.value = answer
        } finally {
            synchronized(lock) {
                site.waiting--
                if (site.waiting == 0 && !site.started) {
                    site.answer.cancel()
                    sites.remove(frontPage, site)
                }
            }
        }
    }

    private fun pageState(url: String): MutableState<IconFetch> =
        synchronized(lock) { pages.getOrPut(url) { mutableStateOf(IconFetch.Unknown) } }

    /** The site of [frontPage] as asked last, or a new one to ask, when it had no icon long enough ago. */
    private fun siteOf(frontPage: String): Site {
        val known = sites[frontPage]
        val answered = known?.answered
        if (known != null && !(answered is IconFetch.Missing && clock() >= answered.retryAt)) return known
        return Site(frontPage).also { sites[frontPage] = it }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun ask(frontPage: String): IconFetch = try {
        findSiteIcon(frontPage)?.let { IconFetch.Found(it) } ?: IconFetch.Missing(clock() + NO_ICON_RETRY_MS)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        logger.debug("Could not reach $frontPage for its icon: $e")
        IconFetch.Missing(clock() + UNREACHABLE_RETRY_MS)
    } catch (e: RuntimeException) {
        logger.warn("Could not read the icon of $frontPage", e)
        IconFetch.Missing(clock() + NO_ICON_RETRY_MS)
    }

    /**
     * A site asked for its icon by [waiting] pages. It waits for its turn, and is asked to the end once it [started].
     */
    private inner class Site(frontPage: String) {
        var waiting = 0
        var started = false

        @Volatile
        var answered: IconFetch? = null

        val answer: Deferred<IconFetch> = scope.async {
            turns.withPermit {
                synchronized(lock) {
                    ensureActive()
                    started = true
                }
                ask(frontPage).also { answered = it }
            }
        }
    }

    companion object {
        /** How many sites are asked for their icons at a time. */
        private const val PARALLEL_SITES = 3

        /** How long a site that had no icon is not asked again. */
        private const val NO_ICON_RETRY_MS = 30 * 60 * 1000L

        /** How long a site that could not be reached, as while offline, is not asked again. */
        private const val UNREACHABLE_RETRY_MS = 60 * 1000L

        private val logger = Logger("MissingIcons")

        @Volatile
        private var shared: MissingIcons? = null

        /** The app's [MissingIcons]. Its first call is on the main thread, as it starts the client it fetches with. */
        fun of(context: Context): MissingIcons = shared ?: synchronized(this) {
            shared ?: create(context.applicationContext).also { shared = it }
        }

        private fun create(context: Context): MissingIcons {
            val client = context.components.core.client
            // An icon loader of its own, with the same icon cache, so that slow sites never hold up the icons shown.
            val icons = BrowserIcons(context, client, jobDispatcher = Dispatchers.IO)
            return MissingIcons(
                findSiteIcon = { frontPage ->
                    fetchSiteIcon(client, frontPage) { icon ->
                        val request = IconRequest(url = frontPage, resources = listOf(icon))
                        icons.loadIcon(request).await().source != Icon.Source.GENERATOR
                    }
                },
                givePage = { url, icon -> icons.loadIcon(IconRequest(url = url, resources = listOf(icon))).await() },
            )
        }
    }
}
