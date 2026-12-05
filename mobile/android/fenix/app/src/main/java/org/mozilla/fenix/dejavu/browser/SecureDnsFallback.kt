/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.core.content.getSystemService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.request.ErrorType
import mozilla.components.concept.fetch.MutableHeaders
import mozilla.components.concept.fetch.Request
import mozilla.components.concept.fetch.Response
import mozilla.components.support.base.log.logger.Logger
import org.mozilla.fenix.R
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.settings.doh.DefaultDohSettingsProvider
import org.mozilla.fenix.settings.doh.ProtectionLevel
import org.mozilla.fenix.settings.doh.Provider
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Moves secure DNS on to the next provider when the one in use cannot be reached (#319). A page whose address is not
 * found while secure DNS is on makes Dejavu ask the provider itself about example.com. When it does not answer, twice,
 * Quad9 gives way to Mullvad, Mullvad to Cloudflare and Cloudflare to secure DNS off; a provider of the user's own
 * gives way to all three. The first that answers is chosen as in the settings, so it stays chosen and nothing is
 * checked again on later pages. A toast says what changed and the pages that failed load again.
 *
 * Providers are asked through Gecko, as pages are: Quad9 and Mullvad only answer HTTP/2, which Android's own
 * HttpURLConnection does not speak. Gecko looks a provider's address up through secure DNS as well, so each next
 * provider is made Gecko's before it is asked, which tries it just as pages will use it.
 *
 * Nothing changes while the network itself does not reach the internet. Secure DNS goes off only at Max Protection, as
 * Increased already uses the network's DNS whenever the provider fails. Secure DNS that about:config manages is left
 * to it. A provider that answered is not asked again for a while, so mistyped addresses cost one check at most.
 */
object SecureDnsFallback {
    private const val CHECKED_NAME = "example.com"
    private const val TIMEOUT_MS = 5_000
    private const val SECOND_TRY_DELAY_MS = 2_000L
    private const val ANSWERED_LATELY_MS = 10 * 60 * 1000L
    private const val MAX_ANSWER_BYTES = 4096

    /** Firefox's captive portal check, which answers "success" when the network reaches the internet. */
    private const val CONNECTIVITY_CHECK = "https://detectportal.firefox.com/success.txt"

    private val logger = Logger("SecureDnsFallback")

    // Only touched on the main thread.
    private val failedSessions = mutableSetOf<EngineSession>()
    private val answeredAt = mutableMapOf<String, Long>()
    private var checking = false

    /** Looks into a page error, on the main thread: an address not found while secure DNS is on is checked. */
    fun onPageError(context: Context, session: EngineSession, errorType: ErrorType) {
        if (errorType != ErrorType.ERROR_UNKNOWN_HOST) return
        val components = context.components
        val dns = DefaultDohSettingsProvider(components.core.engine, components.settings)
        val level = dns.getSelectedProtectionLevel()
        val provider = dns.getSelectedProvider()
        val secureDnsOn = level == ProtectionLevel.Increased || level == ProtectionLevel.Max
        if (!secureDnsOn || provider == null || answeredLately(provider.url)) return
        failedSessions += session
        if (checking) return
        checking = true
        components.applicationScope.launch(Dispatchers.Main) {
            try {
                checkProvider(context.applicationContext, dns, level, provider)
            } finally {
                checking = false
                failedSessions.clear()
            }
        }
    }

    private suspend fun checkProvider(
        context: Context,
        dns: DefaultDohSettingsProvider,
        level: ProtectionLevel,
        current: Provider,
    ) {
        if (managedByAboutConfig(context)) return
        if (answersInTwoTries(context, current.url)) {
            answeredAt[current.url] = SystemClock.elapsedRealtime()
        } else if (networkWorks(context)) {
            moveOn(context, dns, level, current)
        }
    }

    /** Keeps the first next provider that answers, or turns secure DNS off at Max Protection when none does. */
    private suspend fun moveOn(
        context: Context,
        dns: DefaultDohSettingsProvider,
        level: ProtectionLevel,
        current: Provider,
    ) {
        val engineSettings = context.components.core.engine.settings
        val next = nextProviders(current, dns.getDefaultProviders()).firstOrNull {
            engineSettings.dohProviderUrl = it.url
            answersInTwoTries(context, it.url)
        }
        if (next == null) engineSettings.dohProviderUrl = current.url
        val message = when {
            next != null -> {
                dns.setProtectionLevel(level, next)
                context.getString(R.string.dejavu_secure_dns_switched, nameOf(current), next.name)
            }
            level == ProtectionLevel.Max -> {
                dns.setProtectionLevel(ProtectionLevel.Off, null)
                context.getString(R.string.dejavu_secure_dns_off)
            }
            else -> return
        }
        logger.info(message)
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        reloadFailedTabs(context)
    }

    private fun answeredLately(url: String): Boolean =
        answeredAt[url]?.let { SystemClock.elapsedRealtime() - it < ANSWERED_LATELY_MS } == true

    private suspend fun managedByAboutConfig(context: Context): Boolean {
        val changed = withTimeoutOrNull(TIMEOUT_MS.toLong()) {
            suspendCancellableCoroutine { continuation ->
                Protection.readChangedPrefs(context.components.core.engine) { continuation.resume(it) }
            }
        }
        return changed != null && Protection.SECURE_DNS.isManagedBy(changed)
    }

    /** Whether the provider at [providerUrl] answers, asked once more a little later when it does not at first. */
    private suspend fun answersInTwoTries(context: Context, providerUrl: String): Boolean =
        answers(context, providerUrl) || run {
            delay(SECOND_TRY_DELAY_MS)
            answers(context, providerUrl)
        }

    /** Whether the provider at [providerUrl], asked through Gecko, answers a DNS question about [CHECKED_NAME]. */
    private suspend fun answers(context: Context, providerUrl: String): Boolean = withContext(Dispatchers.IO) {
        val query = Base64.getUrlEncoder().withoutPadding().encodeToString(dnsQuery(CHECKED_NAME))
        val separator = if ('?' in providerUrl) '&' else '?'
        val request = Request(
            url = "$providerUrl${separator}dns=$query",
            headers = MutableHeaders("Accept" to "application/dns-message"),
            readTimeout = TIMEOUT_MS.toLong() to TimeUnit.MILLISECONDS,
            cookiePolicy = Request.CookiePolicy.OMIT,
            useCaches = false,
        )
        try {
            context.components.core.client.fetch(request).use { response ->
                response.status == Response.SUCCESS &&
                    isDnsAnswer(response.body.useStream { it.readAtMost(MAX_ANSWER_BYTES) })
            }
        } catch (e: IOException) {
            logger.info("No answer from $providerUrl: $e")
            false
        } catch (e: IllegalArgumentException) {
            logger.info("Not an address to ask: $providerUrl: $e")
            false
        }
    }

    /**
     * Whether the phone's network reaches the internet, so the providers failing is theirs and not the network's. It
     * is asked outside Gecko, which would look the address up through the failing secure DNS.
     */
    private suspend fun networkWorks(context: Context): Boolean {
        val connectivity = context.getSystemService<ConnectivityManager>()
        val validated = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        return validated && withContext(Dispatchers.IO) { connectivityCheckAnswers() }
    }

    private fun connectivityCheckAnswers(): Boolean = try {
        val connection = URL(CONNECTIVITY_CHECK).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.responseCode == HttpURLConnection.HTTP_OK &&
                connection.inputStream.use { it.readAtMost(MAX_ANSWER_BYTES) }.decodeToString().startsWith("success")
        } finally {
            connection.disconnect()
        }
    } catch (e: IOException) {
        logger.info("No answer from $CONNECTIVITY_CHECK: $e")
        false
    }

    private fun reloadFailedTabs(context: Context) {
        val state = context.components.core.store.state
        (state.tabs + state.customTabs)
            .filter { it.engineState.engineSession in failedSessions }
            .forEach { context.components.useCases.sessionUseCases.reload(it.id) }
    }

    private fun nameOf(provider: Provider): String = when (provider) {
        is Provider.BuiltIn -> provider.name
        else -> Uri.parse(provider.url).host ?: provider.url
    }
}

/**
 * The providers secure DNS moves on to, in order, when [current] cannot be reached: the built-in ones after it, or all
 * of them after a provider of the user's own.
 */
internal fun nextProviders(current: Provider, providers: List<Provider>): List<Provider.BuiltIn> {
    val builtIn = providers.filterIsInstance<Provider.BuiltIn>()
    return builtIn.drop(builtIn.indexOfFirst { it.url == current.url } + 1)
}

/** A DNS question, in the wire format DNS over HTTPS carries, for the A records of [name], with the id 0. */
internal fun dnsQuery(name: String): ByteArray = ByteArrayOutputStream().apply {
    write(byteArrayOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
    name.split('.').forEach { label ->
        write(label.length)
        write(label.toByteArray())
    }
    write(byteArrayOf(0, 0, 1, 0, 1))
}.toByteArray()

/** Whether [response] is the answer to a [dnsQuery]: its id, marked as a response, and no error. */
internal fun isDnsAnswer(response: ByteArray): Boolean =
    response.size >= DNS_HEADER_BYTES &&
        response[0].toInt() == 0 &&
        response[1].toInt() == 0 &&
        response[DNS_FLAGS_BYTE].toInt() and DNS_RESPONSE_BIT != 0 &&
        response[DNS_RCODE_BYTE].toInt() and DNS_RCODE_MASK == 0

private const val DNS_HEADER_BYTES = 12
private const val DNS_FLAGS_BYTE = 2
private const val DNS_RCODE_BYTE = 3
private const val DNS_RESPONSE_BIT = 0x80
private const val DNS_RCODE_MASK = 0x0F

private fun InputStream.readAtMost(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(minOf(limit, DEFAULT_BUFFER_SIZE))
    while (out.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (count < 0) break
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}
