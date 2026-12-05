/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.fenix.settings.doh.Provider

class SecureDnsFallbackTest {
    private val quad9 = Provider.BuiltIn("https://dns.quad9.net/dns-query", "Quad9", default = true)
    private val mullvad = Provider.BuiltIn("https://dns.mullvad.net/dns-query", "Mullvad")
    private val cloudflare = Provider.BuiltIn("https://cloudflare-dns.com/dns-query", "Cloudflare")
    private val own = Provider.Custom("https://doh.example/dns-query")
    private val providers = listOf(quad9, mullvad, cloudflare, own)

    @Test
    fun `Quad9 gives way to Mullvad, then Cloudflare, and Cloudflare to secure DNS off`() {
        assertEquals(listOf(mullvad, cloudflare), nextProviders(quad9, providers))
        assertEquals(listOf(cloudflare), nextProviders(mullvad, providers))
        assertEquals(emptyList<Provider>(), nextProviders(cloudflare, providers))
    }

    @Test
    fun `a provider of the user's own gives way to every built-in one`() {
        assertEquals(listOf(quad9, mullvad, cloudflare), nextProviders(own, providers))
    }

    @Test
    fun `the question asks for the A records of the name, with the id 0 and recursion desired`() {
        val expected = byteArrayOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0) +
            byteArrayOf(7) + "example".toByteArray() + byteArrayOf(3) + "com".toByteArray() +
            byteArrayOf(0, 0, 1, 0, 1)

        assertArrayEquals(expected, dnsQuery("example.com"))
    }

    @Test
    fun `only a response to the question without an error counts as an answer`() {
        val header = byteArrayOf(0, 0, 0x81.toByte(), 0x80.toByte(), 0, 1, 0, 1, 0, 0, 0, 0)

        assertTrue(isDnsAnswer(header))
        assertFalse(isDnsAnswer(header.copyOf().also { it[3] = 0x82.toByte() }))
        assertFalse(isDnsAnswer(header.copyOf().also { it[2] = 0x01 }))
        assertFalse(isDnsAnswer(header.copyOf().also { it[1] = 7 }))
        assertFalse(isDnsAnswer(header.copyOf(8)))
        assertFalse(isDnsAnswer("<html>captive portal</html>".toByteArray()))
    }
}
