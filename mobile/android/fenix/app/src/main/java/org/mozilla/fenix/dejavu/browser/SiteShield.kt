/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import java.math.BigInteger
import java.security.MessageDigest
import java.security.cert.CertificateParsingException
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.util.Date
import java.util.concurrent.TimeUnit
import mozilla.components.browser.state.state.SecurityInfo
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.state.WebExtensionState
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.geckoview.GeckoSession

/** What kind of page a tab shows, which decides what the shield of the address bar tells about it (#327). */
internal enum class PageKind {
    /** A web page that came over an encrypted connection the browser trusts. */
    SECURE,

    /** A web page that came over http, or over a connection the browser does not trust. */
    NOT_SECURE,

    /** A web page whose connection the browser has not told yet, as when it starts loading. */
    LOADING,

    /** A file of the device, opened from another app or from the downloads. */
    LOCAL_FILE,

    /** A page of the browser itself or of an extension, which no website sent. */
    BUILT_IN,
}

/** The [PageKind] of the page at [url], whose connection is [security]. */
internal fun pageKindOf(url: String, security: SecurityInfo): PageKind = when {
    url.startsWith("content://") || url.startsWith("file://") -> PageKind.LOCAL_FILE
    !url.startsWith("https://") && !url.startsWith("http://") -> PageKind.BUILT_IN
    security == SecurityInfo.Unknown -> PageKind.LOADING
    security.isSecure -> PageKind.SECURE
    else -> PageKind.NOT_SECURE
}

/**
 * The look of the shield at the start of the address field: its [icon], in the icon style picked in Customize, and
 * what it tells screen readers, [description].
 */
internal enum class ShieldLook(@param:DrawableRes val icon: Int, @param:StringRes val description: Int) {
    /** A secure connection, and trackers are blocked. */
    PROTECTED(R.drawable.dejavu_ic_shield_24, R.string.dejavu_shield_look_protected),

    /** A secure connection, but tracking protection is off for the site or in the tab. */
    UNPROTECTED(R.drawable.dejavu_ic_shield_off_24, R.string.dejavu_shield_look_unprotected),

    /** A connection that is not secure. */
    NOT_SECURE(R.drawable.dejavu_ic_shield_alert_24, R.string.connection_security_panel_not_secure),

    /** A file of the device. */
    LOCAL_FILE(iconsR.drawable.mozac_ic_page_portrait_24, R.string.connection_security_panel_local_pdf),

    /** A page of the browser, or a page whose connection is not known yet. */
    NEUTRAL(R.drawable.dejavu_ic_shield_plain_24, R.string.dejavu_shield),
}

/** The [ShieldLook] of a page of [kind], where tracking protection is on when [blocksTrackers]. */
internal fun shieldLookOf(kind: PageKind, blocksTrackers: Boolean): ShieldLook = when (kind) {
    PageKind.SECURE -> if (blocksTrackers) ShieldLook.PROTECTED else ShieldLook.UNPROTECTED
    PageKind.NOT_SECURE -> ShieldLook.NOT_SECURE
    PageKind.LOCAL_FILE -> ShieldLook.LOCAL_FILE
    PageKind.LOADING, PageKind.BUILT_IN -> ShieldLook.NEUTRAL
}

/** Whether tracking protection works on the page of this tab: it is on in the tab, and the site is no exception. */
internal val TabSessionState.blocksTrackers: Boolean
    get() = trackingProtection.enabled && !trackingProtection.ignoredOnTrackingProtection

/** How a certificate meets Certificate Transparency, which makes certificates public so wrongly made ones are seen. */
internal enum class Transparency { NOT_APPLICABLE, COMPLIANT, NOT_COMPLIANT }

/**
 * The details of the encrypted connection a page came over, as the shield shows them, from
 * [GeckoSession.ConnectionDetails].
 *
 * @property protocol The TLS version, like "TLS 1.3".
 * @property cipherSuite The cipher suite, like "TLS_AES_128_GCM_SHA256".
 * @property secretKeyBits The length of the cipher's key, in bits, or 0 when not told.
 * @property keyExchange The group the keys were agreed in, as Gecko names it, like "x25519" or "mlkem768x25519".
 * @property signatureScheme How the server signed the handshake, like "ECDSA-P256-SHA256".
 * @property httpVersion The version of HTTP the requests go over, like "HTTP/2".
 * @property encryptedClientHello Whether Encrypted Client Hello hid the site's name from the network.
 * @property privateDns Whether the site's address was looked up over secure DNS.
 * @property extendedValidation Whether the certificate is an Extended Validation one.
 * @property transparency How the certificate meets Certificate Transparency.
 * @property builtInRoot Whether the chain ends in a root the browser trusts by itself, not one added on the device.
 * @property strictTransportSecurity Whether the site asked to be loaded over https only (HSTS).
 * @property certificateException Whether the certificate is only trusted through an exception the user added.
 * @property chain The certificates from the site's own up to the root.
 */
internal data class ConnectionFacts(
    val protocol: String?,
    val cipherSuite: String?,
    val secretKeyBits: Int,
    val keyExchange: String?,
    val signatureScheme: String?,
    val httpVersion: String?,
    val encryptedClientHello: Boolean,
    val privateDns: Boolean,
    val extendedValidation: Boolean,
    val transparency: Transparency,
    val builtInRoot: Boolean,
    val strictTransportSecurity: Boolean,
    val certificateException: Boolean,
    val chain: List<X509Certificate>,
) {
    /** Whether the keys were agreed in a way that also holds against quantum computers, as ML-KEM does. */
    val isPostQuantum: Boolean
        get() = keyExchange?.lowercase()?.let { "mlkem" in it || "kyber" in it || "xyber" in it } == true

    companion object {
        /** The facts of [details]. */
        fun of(details: GeckoSession.ConnectionDetails) = ConnectionFacts(
            protocol = tlsName(details.protocolVersion),
            cipherSuite = details.cipherSuite,
            secretKeyBits = details.secretKeyBits,
            keyExchange = details.keyExchangeGroup?.takeUnless { it == "none" },
            signatureScheme = details.signatureScheme?.takeUnless { it == "none" },
            httpVersion = httpVersionOf(details.applicationProtocol),
            encryptedClientHello = details.encryptedClientHello,
            privateDns = details.privateDns,
            extendedValidation = details.extendedValidation,
            transparency = transparencyOf(details.certificateTransparency),
            builtInRoot = details.builtInRoot,
            strictTransportSecurity = details.strictTransportSecurity,
            certificateException = details.certificateException,
            chain = details.certificateChain,
        )
    }
}

/** The name of the TLS version Gecko numbers [version], like "TLS 1.3", or `null` for a number it does not use. */
internal fun tlsName(version: Int): String? = when (version) {
    GeckoSession.ConnectionDetails.PROTOCOL_SSL_3 -> "SSL 3.0"
    GeckoSession.ConnectionDetails.PROTOCOL_TLS_1_0 -> "TLS 1.0"
    GeckoSession.ConnectionDetails.PROTOCOL_TLS_1_1 -> "TLS 1.1"
    GeckoSession.ConnectionDetails.PROTOCOL_TLS_1_2 -> "TLS 1.2"
    GeckoSession.ConnectionDetails.PROTOCOL_TLS_1_3 -> "TLS 1.3"
    else -> null
}

/** Whether the TLS version named [protocol] is one browsers no longer trust to keep a connection private. */
internal fun isOutdatedTls(protocol: String?): Boolean = protocol == "SSL 3.0" || protocol == "TLS 1.0" ||
    protocol == "TLS 1.1"

/** The version of HTTP the application protocol [alpn] agreed in the handshake stands for, like "HTTP/2" for "h2". */
internal fun httpVersionOf(alpn: String?): String? = when {
    alpn.isNullOrBlank() -> null
    alpn.startsWith("h3") -> "HTTP/3"
    alpn == "h2" -> "HTTP/2"
    alpn.equals("http/1.1", ignoreCase = true) -> "HTTP/1.1"
    alpn.equals("http/1.0", ignoreCase = true) -> "HTTP/1.0"
    else -> alpn
}

private fun transparencyOf(status: Int): Transparency = when (status) {
    GeckoSession.ConnectionDetails.TRANSPARENCY_COMPLIANT -> Transparency.COMPLIANT
    GeckoSession.ConnectionDetails.TRANSPARENCY_NOT_ENOUGH_PROOFS,
    GeckoSession.ConnectionDetails.TRANSPARENCY_NOT_DIVERSE_PROOFS,
    -> Transparency.NOT_COMPLIANT
    else -> Transparency.NOT_APPLICABLE
}

/**
 * The cipher that encrypts what goes over the connection, from the name of its cipher suite [suite]: "AES-128-GCM" for
 * "TLS_AES_128_GCM_SHA256" or "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256", "ChaCha20-Poly1305" for the ChaCha ones.
 */
internal fun cipherNameOf(suite: String): String {
    val cipher = if ("_WITH_" in suite) suite.substringAfter("_WITH_") else suite.removePrefix("TLS_")
    // The hash after the cipher only proves the handshake, so it is left out.
    val withoutHash = cipher.substringBeforeLast('_').takeIf { '_' in cipher } ?: cipher
    return if (withoutHash.startsWith("CHACHA20_POLY1305")) {
        "ChaCha20-Poly1305"
    } else {
        withoutHash.replace('_', '-')
    }
}

/**
 * How the key exchange [group], as Gecko names it, is known: "X25519", "P-256", or "X25519 + ML-KEM-768" for the
 * post-quantum hybrid "mlkem768x25519".
 */
internal fun keyExchangeNameOf(group: String): String = when (group.lowercase()) {
    "x25519" -> "X25519"
    "p256" -> "P-256"
    "p384" -> "P-384"
    "p521" -> "P-521"
    "mlkem768x25519" -> "X25519 + ML-KEM-768"
    "secp256r1mlkem768" -> "P-256 + ML-KEM-768"
    "secp384r1mlkem1024" -> "P-384 + ML-KEM-1024"
    "mlkem1024" -> "ML-KEM-1024"
    "xyber768d00" -> "X25519 + Kyber-768"
    else -> group
}

/**
 * The key of a certificate: its [algorithm], like "RSA" or "ECDSA", how many [bits] long it is, and the [curve] of an
 * elliptic curve key, like "P-256".
 */
internal data class PublicKeyFacts(val algorithm: String, val bits: Int?, val curve: String?)

/**
 * The algorithm a certificate is signed with: the [hash], like "SHA-256", and the [algorithm] that signs it, like "RSA"
 * or "ECDSA". [hash] is `null` for algorithms that name no hash of their own, like Ed25519.
 */
internal data class SignatureFacts(val hash: String?, val algorithm: String)

/**
 * What the shield shows of a certificate.
 *
 * @property subjectName The common name the certificate was issued to, like "www.example.com".
 * @property subjectOrganization The organization it was issued to, which only some certificates name.
 * @property issuerName The common name of the authority that issued it, like "R11".
 * @property issuerOrganization The organization of that authority, like "Let's Encrypt".
 * @property validFrom When it became valid.
 * @property validUntil When it stops being valid.
 * @property publicKey Its key.
 * @property signature How the authority signed it.
 * @property serialNumber Its serial number, in hexadecimal bytes.
 * @property sha256Fingerprint The SHA-256 hash of the whole certificate, in hexadecimal bytes.
 * @property otherNames How many other names of sites it is valid for.
 */
internal data class CertificateFacts(
    val subjectName: String?,
    val subjectOrganization: String?,
    val issuerName: String?,
    val issuerOrganization: String?,
    val validFrom: Date,
    val validUntil: Date,
    val publicKey: PublicKeyFacts?,
    val signature: SignatureFacts,
    val serialNumber: String,
    val sha256Fingerprint: String,
    val otherNames: Int,
) {
    /** How many whole days are left until it stops being valid at [now], negative once it stopped. */
    fun daysLeft(now: Long = System.currentTimeMillis()): Long =
        TimeUnit.MILLISECONDS.toDays(validUntil.time - now)

    /** The name to show for the certificate in its chain: its common name, or else its organization. */
    val shownName: String?
        get() = subjectName ?: subjectOrganization

    companion object {
        /** The facts of [certificate]. */
        fun of(certificate: X509Certificate): CertificateFacts {
            val subject = certificate.subjectX500Principal.name
            val issuer = certificate.issuerX500Principal.name
            val subjectName = distinguishedNameValue(subject, "CN")
            return CertificateFacts(
                subjectName = subjectName,
                subjectOrganization = distinguishedNameValue(subject, "O"),
                issuerName = distinguishedNameValue(issuer, "CN"),
                issuerOrganization = distinguishedNameValue(issuer, "O"),
                validFrom = certificate.notBefore,
                validUntil = certificate.notAfter,
                publicKey = publicKeyOf(certificate),
                signature = signatureOf(certificate.sigAlgName),
                serialNumber = hexBytes(certificate.serialNumber),
                sha256Fingerprint = hexBytes(MessageDigest.getInstance("SHA-256").digest(certificate.encoded)),
                otherNames = dnsNamesOf(certificate).count { !it.equals(subjectName, ignoreCase = true) },
            )
        }
    }
}

private fun publicKeyOf(certificate: X509Certificate): PublicKeyFacts? = when (val key = certificate.publicKey) {
    is RSAPublicKey -> PublicKeyFacts("RSA", key.modulus.bitLength(), null)
    is ECPublicKey -> {
        val bits = key.params.curve.field.fieldSize
        PublicKeyFacts("ECDSA", bits, NIST_CURVES[bits])
    }
    null -> null
    else -> when (key.algorithm) {
        "Ed25519", "EdDSA" -> PublicKeyFacts("Ed25519", null, null)
        else -> PublicKeyFacts(key.algorithm, null, null)
    }
}

/** The NIST curves of elliptic curve keys by their length in bits, which the curves of web certificates are. */
private val NIST_CURVES = mapOf(256 to "P-256", 384 to "P-384", 521 to "P-521")

/**
 * How the Java name of a signature algorithm, [name], is known: "SHA256withRSA" signs a SHA-256 hash with RSA,
 * "SHA384withECDSA" a SHA-384 hash with ECDSA, and "SHA256withRSAandMGF1" or "RSASSA-PSS" with RSA-PSS.
 */
internal fun signatureOf(name: String): SignatureFacts {
    val match = Regex("^SHA-?(\\d+)with(.+)$", RegexOption.IGNORE_CASE).find(name)
    if (match != null) {
        val (bits, algorithm) = match.destructured
        val signer = when {
            algorithm.contains("MGF1", ignoreCase = true) -> "RSA-PSS"
            else -> algorithm.uppercase()
        }
        return SignatureFacts("SHA-$bits", signer)
    }
    return when (name.uppercase()) {
        "RSASSA-PSS" -> SignatureFacts(null, "RSA-PSS")
        "ED25519" -> SignatureFacts(null, "Ed25519")
        else -> SignatureFacts(null, name)
    }
}

/**
 * The value of [attribute], like "CN" or "O", in the distinguished name [name] as [javax.security.auth.x500.X500Principal]
 * writes it (RFC 2253), with its escapes undone, or `null` when it has none.
 */
internal fun distinguishedNameValue(name: String, attribute: String): String? {
    val parts = mutableListOf<String>()
    var start = 0
    var escaped = false
    name.forEachIndexed { index, char ->
        when {
            escaped -> escaped = false
            char == '\\' -> escaped = true
            char == ',' || char == '+' -> {
                parts += name.substring(start, index)
                start = index + 1
            }
        }
    }
    parts += name.substring(start)
    return parts.firstNotNullOfOrNull { part ->
        val key = part.substringBefore('=').trim()
        part.substringAfter('=', "").takeIf { key.equals(attribute, ignoreCase = true) }
    }?.replace(Regex("\\\\(.)"), "$1")?.trim()?.takeIf { it.isNotEmpty() }
}

private fun dnsNamesOf(certificate: X509Certificate): List<String> = try {
    certificate.subjectAlternativeNames.orEmpty()
        .filter { it.size >= 2 && it[0] == DNS_NAME_TYPE }
        .mapNotNull { it[1] as? String }
} catch (_: CertificateParsingException) {
    emptyList()
}

private const val DNS_NAME_TYPE = 2

/** [bytes] as hexadecimal pairs, like "0A:FF:3C". */
internal fun hexBytes(bytes: ByteArray): String =
    bytes.joinToString(":") { (it.toInt() and BYTE_MASK).toString(HEX).padStart(2, '0').uppercase() }

/** [number] as hexadecimal pairs, like "0A:FF:3C" for a serial number. */
internal fun hexBytes(number: BigInteger): String {
    val hex = number.abs().toString(HEX).uppercase()
    return (if (hex.length % 2 == 1) "0$hex" else hex).chunked(2).joinToString(":")
}

private const val BYTE_MASK = 0xFF
private const val HEX = 16

/** How uBlock Origin works on the page of a tab, as the shield shows it. */
internal sealed interface BlockerState {
    /** It is not added, nor about to be. */
    data object Missing : BlockerState

    /** Dejavu is adding it. */
    data object Adding : BlockerState

    /** It is added but turned off. */
    data object TurnedOff : BlockerState

    /** It is not allowed in private tabs, and the tab is a private one. */
    data object NotInPrivateTabs : BlockerState

    /** The user turned it off for the site, from its own panel. */
    data object OffForSite : BlockerState

    /** It blocks on the page: the number of requests it blocked so far, like "12" or "1.2k", when it told. */
    data class On(val blocked: String?) : BlockerState
}

/**
 * The [BlockerState] of uBlock Origin, [extension] when it is added, on a page whose button of uBlock Origin has
 * [title], in a private tab when [isPrivate]. Dejavu adds it when it is missing and [adding].
 */
internal fun blockerStateOf(
    extension: WebExtensionState?,
    title: String?,
    isPrivate: Boolean,
    adding: Boolean,
): BlockerState = when {
    extension == null -> if (adding) BlockerState.Adding else BlockerState.Missing
    !extension.enabled -> BlockerState.TurnedOff
    isPrivate && !extension.allowedInPrivateBrowsing -> BlockerState.NotInPrivateTabs
    else -> when (val told = blockedCountIn(title)) {
        "off" -> BlockerState.OffForSite
        null, "", "!" -> BlockerState.On(null)
        else -> BlockerState.On(told)
    }
}

/**
 * What uBlock Origin writes in brackets at the end of the title of its button for a tab, as Android shows no badges:
 * how many requests it blocked on the page, like "uBlock Origin (12)", or "off" where the user turned it off.
 */
internal fun blockedCountIn(title: String?): String? =
    title?.let { Regex("\\(([^()]*)\\)\\s*$").find(it)?.groupValues?.get(1)?.trim() }

/** Whether secure DNS leaves [host] to the network's DNS by one of [exceptions], which cover their subdomains too. */
internal fun isDnsException(host: String, exceptions: Collection<String>): Boolean =
    exceptions.any { coversHost(it, host) }

/**
 * [exceptions] of secure DNS with the site at [host] made one, as [domain], when [excluded], or else no longer one:
 * every exception that covers it is taken out.
 */
internal fun withDnsException(
    exceptions: List<String>,
    host: String,
    domain: String,
    excluded: Boolean,
): List<String> = when {
    excluded && isDnsException(host, exceptions) -> exceptions
    excluded -> exceptions + domain
    else -> exceptions.filterNot { coversHost(it, host) }
}

private fun coversHost(exception: String, host: String): Boolean {
    val domain = exception.trim().trimEnd('.').removePrefix("*.").lowercase()
    val name = host.trimEnd('.').lowercase()
    return domain.isNotEmpty() && (name == domain || name.endsWith(".$domain"))
}

/** Whether [host] is an IP address rather than a name, which needs no DNS. */
internal fun isIpAddress(host: String): Boolean = ':' in host || host.all { it.isDigit() || it == '.' }
