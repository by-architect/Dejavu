/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import java.math.BigInteger
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import mozilla.components.browser.state.state.SecurityInfo
import mozilla.components.browser.state.state.WebExtensionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteShieldTest {
    @Test
    fun `a page is secure, not secure or loading by its connection, and files and browser pages have none`() {
        assertEquals(PageKind.SECURE, pageKindOf("https://example.com/", SecurityInfo.Secure("example.com")))
        assertEquals(PageKind.NOT_SECURE, pageKindOf("http://example.com/", SecurityInfo.Insecure()))
        assertEquals(PageKind.NOT_SECURE, pageKindOf("https://expired.example/", SecurityInfo.Insecure()))
        assertEquals(PageKind.LOADING, pageKindOf("https://example.com/", SecurityInfo.Unknown))
        assertEquals(PageKind.LOCAL_FILE, pageKindOf("content://downloads/1", SecurityInfo.Unknown))
        assertEquals(PageKind.LOCAL_FILE, pageKindOf("file:///sdcard/page.html", SecurityInfo.Unknown))
        assertEquals(PageKind.BUILT_IN, pageKindOf("about:config", SecurityInfo.Insecure()))
        assertEquals(PageKind.BUILT_IN, pageKindOf("moz-extension://1234/popup.html", SecurityInfo.Unknown))
    }

    @Test
    fun `the shield shows whether trackers are blocked on a secure page and warns on a page that is not secure`() {
        assertEquals(ShieldLook.PROTECTED, shieldLookOf(PageKind.SECURE, blocksTrackers = true))
        assertEquals(ShieldLook.UNPROTECTED, shieldLookOf(PageKind.SECURE, blocksTrackers = false))
        assertEquals(ShieldLook.NOT_SECURE, shieldLookOf(PageKind.NOT_SECURE, blocksTrackers = true))
        assertEquals(ShieldLook.LOCAL_FILE, shieldLookOf(PageKind.LOCAL_FILE, blocksTrackers = true))
        assertEquals(ShieldLook.NEUTRAL, shieldLookOf(PageKind.LOADING, blocksTrackers = true))
        assertEquals(ShieldLook.NEUTRAL, shieldLookOf(PageKind.BUILT_IN, blocksTrackers = false))
    }

    @Test
    fun `TLS versions are named as people know them, and those before 1_2 are outdated`() {
        assertEquals("TLS 1.3", tlsName(4))
        assertEquals("TLS 1.2", tlsName(3))
        assertEquals("SSL 3.0", tlsName(0))
        assertNull(tlsName(-1))
        assertTrue(isOutdatedTls("TLS 1.1"))
        assertTrue(isOutdatedTls("TLS 1.0"))
        assertFalse(isOutdatedTls("TLS 1.2"))
        assertFalse(isOutdatedTls(null))
    }

    @Test
    fun `the application protocol of the handshake tells the HTTP version`() {
        assertEquals("HTTP/3", httpVersionOf("h3"))
        assertEquals("HTTP/2", httpVersionOf("h2"))
        assertEquals("HTTP/1.1", httpVersionOf("http/1.1"))
        assertNull(httpVersionOf(""))
        assertNull(httpVersionOf(null))
    }

    @Test
    fun `the cipher is read from TLS 1_3 and TLS 1_2 cipher suites, without the hash of the handshake`() {
        assertEquals("AES-128-GCM", cipherNameOf("TLS_AES_128_GCM_SHA256"))
        assertEquals("AES-256-GCM", cipherNameOf("TLS_AES_256_GCM_SHA384"))
        assertEquals("ChaCha20-Poly1305", cipherNameOf("TLS_CHACHA20_POLY1305_SHA256"))
        assertEquals("AES-128-GCM", cipherNameOf("TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256"))
        assertEquals("AES-128-CBC", cipherNameOf("TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA"))
    }

    @Test
    fun `key exchanges are named as people know them, and the ML-KEM ones are post-quantum`() {
        assertEquals("X25519", keyExchangeNameOf("x25519"))
        assertEquals("P-256", keyExchangeNameOf("P256"))
        assertEquals("X25519 + ML-KEM-768", keyExchangeNameOf("mlkem768x25519"))
        assertEquals("FF 2048", keyExchangeNameOf("FF 2048"))
        assertTrue(facts(keyExchange = "mlkem768x25519").isPostQuantum)
        assertTrue(facts(keyExchange = "xyber768d00").isPostQuantum)
        assertFalse(facts(keyExchange = "x25519").isPostQuantum)
        assertFalse(facts(keyExchange = null).isPostQuantum)
    }

    @Test
    fun `signature algorithms are split into their hash and the algorithm that signs it`() {
        assertEquals(SignatureFacts("SHA-256", "RSA"), signatureOf("SHA256withRSA"))
        assertEquals(SignatureFacts("SHA-384", "ECDSA"), signatureOf("SHA384withECDSA"))
        assertEquals(SignatureFacts("SHA-256", "RSA-PSS"), signatureOf("SHA256withRSAandMGF1"))
        assertEquals(SignatureFacts(null, "RSA-PSS"), signatureOf("RSASSA-PSS"))
        assertEquals(SignatureFacts(null, "Ed25519"), signatureOf("Ed25519"))
    }

    @Test
    fun `values are read out of distinguished names, escapes undone`() {
        val name = "CN=www.example.com,O=Example\\, Inc.,C=US"

        assertEquals("www.example.com", distinguishedNameValue(name, "CN"))
        assertEquals("Example, Inc.", distinguishedNameValue(name, "O"))
        assertEquals("US", distinguishedNameValue(name, "c"))
        assertNull(distinguishedNameValue(name, "OU"))
        assertEquals("b", distinguishedNameValue("CN=a+O=b", "O"))
    }

    @Test
    fun `bytes and serial numbers are written as hexadecimal pairs`() {
        assertEquals("0A:FF:00", hexBytes(byteArrayOf(0x0A, -1, 0)))
        assertEquals("01:23:4F", hexBytes(BigInteger("1234F", 16)))
        assertEquals("AB:CD", hexBytes(BigInteger("ABCD", 16)))
    }

    @Test
    fun `an RSA certificate tells to whom and by whom it was issued, its key, signature and fingerprint`() {
        val facts = CertificateFacts.of(certificate(RSA_CERTIFICATE))

        assertEquals("www.example.com", facts.subjectName)
        assertEquals("Example, Inc.", facts.subjectOrganization)
        assertEquals("www.example.com", facts.issuerName)
        assertEquals("Example, Inc.", facts.issuerOrganization)
        assertEquals(PublicKeyFacts("RSA", 2048, null), facts.publicKey)
        assertEquals(SignatureFacts("SHA-256", "RSA"), facts.signature)
        assertEquals("55:4A:1F:24:F6:65:1F:67:A0:AE:42:89:07:BE:3B:89:2E:60:4E:99", facts.serialNumber)
        assertEquals(
            "D2:B4:C5:11:0A:82:E9:FA:F5:18:1D:07:0E:2B:31:53:E9:56:F8:71:94:55:BB:1B:C4:BB:64:53:F3:84:F7:EA",
            facts.sha256Fingerprint,
        )
        assertEquals(2, facts.otherNames)
        assertEquals("www.example.com", facts.shownName)
    }

    @Test
    fun `an elliptic curve certificate names its curve, and one without other names counts none`() {
        val facts = CertificateFacts.of(certificate(EC_CERTIFICATE))

        assertEquals(PublicKeyFacts("ECDSA", 256, "P-256"), facts.publicKey)
        assertEquals(SignatureFacts("SHA-384", "ECDSA"), facts.signature)
        assertEquals("ec.example.org", facts.subjectName)
        assertNull(facts.subjectOrganization)
        assertEquals(0, facts.otherNames)
        assertEquals(
            "18:5B:09:B1:93:F4:D3:CA:0D:1B:2A:FC:04:44:A6:9C:57:C9:32:E8:0D:BA:29:E4:F7:9C:9C:4B:31:0B:6F:9E",
            facts.sha256Fingerprint,
        )
    }

    @Test
    fun `the days a certificate stays valid are counted from now, negative once it expired`() {
        val facts = CertificateFacts.of(certificate(EC_CERTIFICATE))
        val until = facts.validUntil.time

        assertEquals(10L, facts.daysLeft(now = until - TimeUnit.DAYS.toMillis(10)))
        assertEquals(0L, facts.daysLeft(now = until - TimeUnit.HOURS.toMillis(1)))
        assertTrue(facts.daysLeft(now = until + TimeUnit.DAYS.toMillis(2)) < 0)
    }

    @Test
    fun `uBlock Origin's title tells how much it blocked on the page, or that it is off for the site`() {
        val ublock = WebExtensionState(UBlockOrigin.ID, name = "uBlock Origin", allowedInPrivateBrowsing = true)

        assertEquals("12", blockedCountIn("uBlock Origin (12)"))
        assertEquals("off", blockedCountIn("uBlock Origin (off)"))
        assertNull(blockedCountIn("uBlock Origin"))
        assertEquals(BlockerState.On("12"), blockerStateOf(ublock, "uBlock Origin (12)", false, adding = false))
        assertEquals(BlockerState.On("1.2k"), blockerStateOf(ublock, "uBlock Origin (1.2k)", true, adding = false))
        assertEquals(BlockerState.OffForSite, blockerStateOf(ublock, "uBlock Origin (off)", false, adding = false))
        assertEquals(BlockerState.On(null), blockerStateOf(ublock, "uBlock Origin", false, adding = false))
        assertEquals(BlockerState.On(null), blockerStateOf(ublock, "uBlock Origin (!)", false, adding = false))
    }

    @Test
    fun `uBlock Origin that is missing, being added, turned off or not allowed in private tabs says so`() {
        val ublock = WebExtensionState(UBlockOrigin.ID, name = "uBlock Origin", allowedInPrivateBrowsing = false)

        assertEquals(BlockerState.Missing, blockerStateOf(null, null, false, adding = false))
        assertEquals(BlockerState.Adding, blockerStateOf(null, null, false, adding = true))
        assertEquals(
            BlockerState.TurnedOff,
            blockerStateOf(ublock.copy(enabled = false), "uBlock Origin (3)", false, adding = false),
        )
        assertEquals(BlockerState.NotInPrivateTabs, blockerStateOf(ublock, "uBlock Origin (3)", true, adding = false))
        assertEquals(BlockerState.On("3"), blockerStateOf(ublock, "uBlock Origin (3)", false, adding = false))
    }

    @Test
    fun `a secure DNS exception covers its domain and every subdomain`() {
        val exceptions = listOf("example.com", "Intranet.Corp.")

        assertTrue(isDnsException("example.com", exceptions))
        assertTrue(isDnsException("mail.example.com", exceptions))
        assertTrue(isDnsException("wiki.intranet.corp", exceptions))
        assertFalse(isDnsException("notexample.com", exceptions))
        assertFalse(isDnsException("example.org", exceptions))
        assertFalse(isDnsException("example.com", emptyList()))
    }

    @Test
    fun `turning secure DNS off for a site adds its domain once, and on again removes the exceptions covering it`() {
        val exceptions = listOf("other.org")

        assertEquals(
            listOf("other.org", "example.com"),
            withDnsException(exceptions, "www.example.com", "example.com", excluded = true),
        )
        assertEquals(
            listOf("other.org", "example.com"),
            withDnsException(listOf("other.org", "example.com"), "www.example.com", "example.com", excluded = true),
        )
        // Another subdomain of the site does not cover the one shown, so it stays an exception.
        assertEquals(
            listOf("other.org", "mail.example.com"),
            withDnsException(
                listOf("other.org", "example.com", "www.example.com", "mail.example.com"),
                "www.example.com",
                "example.com",
                excluded = false,
            ),
        )
    }

    @Test
    fun `IP addresses need no DNS, names do`() {
        assertTrue(isIpAddress("192.168.1.1"))
        assertTrue(isIpAddress("[::1]"))
        assertTrue(isIpAddress("2001:db8::1"))
        assertFalse(isIpAddress("example.com"))
        assertFalse(isIpAddress("1password.com"))
    }

    private fun facts(keyExchange: String?) = ConnectionFacts(
        protocol = "TLS 1.3",
        cipherSuite = "TLS_AES_128_GCM_SHA256",
        secretKeyBits = 128,
        keyExchange = keyExchange,
        signatureScheme = "ECDSA-P256-SHA256",
        httpVersion = "HTTP/2",
        encryptedClientHello = false,
        privateDns = true,
        extendedValidation = false,
        transparency = Transparency.COMPLIANT,
        builtInRoot = true,
        strictTransportSecurity = false,
        certificateException = false,
        chain = emptyList(),
    )

    private fun certificate(pem: String): X509Certificate =
        CertificateFactory.getInstance("X.509").generateCertificate(pem.byteInputStream()) as X509Certificate

    private companion object {
        // Self-signed certificates made for this test with openssl: RSA 2048 signed with SHA-256, for
        // www.example.com of "Example, Inc." with two other names, and ECDSA P-256 signed with SHA-384.
        val RSA_CERTIFICATE = """
            -----BEGIN CERTIFICATE-----
            MIIDnDCCAoSgAwIBAgIUVUofJPZlH2egrkKJB747iS5gTpkwDQYJKoZIhvcNAQEL
            BQAwPzELMAkGA1UEBhMCVVMxFjAUBgNVBAoMDUV4YW1wbGUsIEluYy4xGDAWBgNV
            BAMMD3d3dy5leGFtcGxlLmNvbTAeFw0yNjEyMTQwNjMzMjRaFw0zNjEyMTEwNjMz
            MjRaMD8xCzAJBgNVBAYTAlVTMRYwFAYDVQQKDA1FeGFtcGxlLCBJbmMuMRgwFgYD
            VQQDDA93d3cuZXhhbXBsZS5jb20wggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEK
            AoIBAQC90ZYhB1sFBhXR8n3/qwP+whQoFVI8KRbq/TzBOFSeFZODRjBMqN3P3ZiW
            Gtzh/ikNxXR69wMKtDJQl3uDr8l8xaOOSXaYK2fyr6FoBjZviuRS4a5c0nU637oc
            jeCx/Juqs3HW/YgDKy+TaOCZw4GdTZfkVuXPxy2FcsyhYO+OUtNgGsqNZkSaaOlY
            zbAMJMO8yqeSQlsfSL0s4MzLFCQnwObwTXXiv3kK+LaVaiMTv8IqVYtQXvzfkWC1
            KMhUmzkFrXFoaaeUdvlCbylrDwH2njyesIqj29VWzoCPlEWyTiMA63Xp+KYN8yHO
            lwaDRS3wU/TMXOAkKcZN36os8AIPAgMBAAGjgY8wgYwwHQYDVR0OBBYEFIR9kfoD
            /X4T+CdDTCJPO8lHIi8QMB8GA1UdIwQYMBaAFIR9kfoD/X4T+CdDTCJPO8lHIi8Q
            MA8GA1UdEwEB/wQFMAMBAf8wOQYDVR0RBDIwMIIPd3d3LmV4YW1wbGUuY29tggtl
            eGFtcGxlLmNvbYIQbWFpbC5leGFtcGxlLmNvbTANBgkqhkiG9w0BAQsFAAOCAQEA
            vKvKALORzLI6STiHfoEiPl+P+qGF/2/+gBqnXqItS/JsAqTYCsi6470yD1H+IYRM
            S0POYTHdU7ojPCfIX+43/bVISZGXZxrXhlxRcmiDcX0wLD1LZmKZwcbqQvqa8F2K
            7VWpZZuAyBc1myvzVsLB2rWdozVCI3EHeV6dATs9jF5tjKkSjKkPABcd0K88rwUt
            c3WQcOA2x1EG4pjpQR650BKn1W6Y1/w7eh25NyJKjRpPXSvC9HNkJxypRqPgX5q9
            TdLemC6+Mgzyz4u5tooaSQlv2bOa/S8lahhnQc/YaMgqNIqpF9TiW5zKQSoeyVrc
            gwxuZV15UAlkP50iu7zRJQ==
            -----END CERTIFICATE-----
        """.trimIndent()

        val EC_CERTIFICATE = """
            -----BEGIN CERTIFICATE-----
            MIIBhjCCAS2gAwIBAgIUEiOAPxiNooIc4ByEgYoTfwiqGxEwCgYIKoZIzj0EAwMw
            GTEXMBUGA1UEAwwOZWMuZXhhbXBsZS5vcmcwHhcNMjYxMjE0MDYzMzI0WhcNMzYx
            MjExMDYzMzI0WjAZMRcwFQYDVQQDDA5lYy5leGFtcGxlLm9yZzBZMBMGByqGSM49
            AgEGCCqGSM49AwEHA0IABASh+zF8e7g6BRmdgw86tW2u1t6OWzAU250oYlcdLa1T
            172p+Rkw5EkwOJg9jlJTW/bqag6gEZi4mTBzAvNe71ajUzBRMB0GA1UdDgQWBBTy
            BflrS7hLe/rUuAFUxvsCbVl4CTAfBgNVHSMEGDAWgBTyBflrS7hLe/rUuAFUxvsC
            bVl4CTAPBgNVHRMBAf8EBTADAQH/MAoGCCqGSM49BAMDA0cAMEQCIFNDnIu7flT6
            eQtiNC+uka865RKi8gkEfhfOJ+kA53ovAiBVSq6JJi7Xfuyx9PdBHma56iPPZ6hG
            GXW9PL0w28H8QQ==
            -----END CERTIFICATE-----
        """.trimIndent()
    }
}
