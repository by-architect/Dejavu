/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import kotlinx.coroutines.runBlocking
import mozilla.components.browser.icons.IconRequest.Resource
import mozilla.components.browser.icons.IconRequest.Resource.Type
import mozilla.components.concept.engine.manifest.Size
import mozilla.components.concept.fetch.Client
import mozilla.components.concept.fetch.MutableHeaders
import mozilla.components.concept.fetch.Request
import mozilla.components.concept.fetch.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.io.InputStream

@RunWith(RobolectricTestRunner::class)
class FrontPageIconsTest {
    @Test
    fun `only pages on https have their icons fetched, from the front page of their site`() {
        assertEquals("https://example.com/", frontPageOf("https://Example.com/a/b?c=d#e"))
        assertEquals("https://example.com:8443/", frontPageOf("https://user:secret@example.com:8443/inbox"))
        assertEquals("https://example.com/", frontPageOf("https://example.com:443/"))
        assertNull(frontPageOf("http://example.com/"))
        assertNull(frontPageOf("about:blank"))
        assertNull(frontPageOf("moz-extension://4a2b/page.html"))
        assertNull(frontPageOf("file:///sdcard/page.html"))
        assertNull(frontPageOf("not an address"))
    }

    @Test
    fun `the icon links of a page are read like Firefox reads them, with their sizes and types`() {
        val html = """
            <html><head>
            <link rel="stylesheet" href="/style.css">
            <link rel="icon" href="/favicon-32.png" sizes="32x32" type="image/PNG">
            <LINK REL="Shortcut Icon" HREF="favicon.ico">
            <link rel=apple-touch-icon href=//cdn.example.com/touch.png sizes=180X180>
            <link rel="fluid-icon" href="https://example.com/fluid.png">
            <link rel="mask-icon" href="/mask.svg">
            </head><body></body></html>
        """.trimIndent()

        assertEquals(
            listOf(
                Resource("https://example.com/favicon-32.png", Type.FAVICON, listOf(Size(32, 32)), "image/png"),
                Resource("https://example.com/docs/favicon.ico", Type.FAVICON),
                Resource("https://cdn.example.com/touch.png", Type.APPLE_TOUCH_ICON, listOf(Size(180, 180))),
                Resource("https://example.com/fluid.png", Type.FLUID_ICON),
            ),
            iconLinksOf(html, "https://example.com/docs/page"),
        )
    }

    @Test
    fun `icons resolve against the page's base address, and only those on https or in the page are kept`() {
        val svg = "data:image/svg+xml,<svg xmlns='http://www.w3.org/2000/svg'><text y='1em'>&#x1F525;</text></svg>"
        val html = """
            <head>
            <link rel="icon" href="icons/a.png?v=1&amp;s=2">
            <base href="https://static.example.net/assets/">
            <link rel="icon" href="http://example.com/insecure.png">
            <link rel="icon" href="javascript:alert(1)">
            <link rel="icon" href="">
            <link rel="icon" href="$svg">
            <link rel="icon" href="data:text/html,<p>A page, not a picture</p>">
            </head>
        """.trimIndent()

        assertEquals(
            listOf(
                "https://static.example.net/assets/icons/a.png?v=1&s=2",
                "data:image/svg+xml,<svg xmlns='http://www.w3.org/2000/svg'><text y='1em'>🔥</text></svg>",
            ),
            iconLinksOf(html, "https://example.com/").map { it.url },
        )
    }

    @Test
    fun `links in comments and scripts are not the page's icons`() {
        val html = """
            <!-- <link rel="icon" href="/old.png"> -->
            <script>document.write('<link rel="icon" href="/written.png">')</script>
            <link rel="icon" href="/real.png" />
        """.trimIndent()

        assertEquals(listOf("https://example.com/real.png"), iconLinksOf(html, "https://example.com/").map { it.url })
    }

    @Test
    fun `a page is read up to the end of its head, even when it comes in small pieces`() {
        val page = "<html><head><link rel=icon href=/a.png></head><body>" + "x".repeat(100_000)

        val whole = page.byteInputStream().readPageStart(256 * 1024)
        val inPieces = Trickle(page.toByteArray()).readPageStart(256 * 1024)

        assertTrue(whole.size < 10_000)
        assertTrue(inPieces.size < 100)
        assertTrue(String(inPieces).contains("</head"))
        assertEquals(1000, ("<head>" + "x".repeat(5000)).byteInputStream().readPageStart(1000).size)
    }

    @Test
    fun `the front page is asked without cookies, and its icons are tried in Firefox's order`() {
        val html = """
            <link rel="icon" href="/small.png" sizes="16x16">
            <link rel="icon" href="/big.png" sizes="192x192">
            <link rel="apple-touch-icon" href="/touch.png">
        """.trimIndent()
        val client = FakeClient { page("https://www.example.com/", html) }
        val tried = mutableListOf<String>()

        val icon = runBlocking {
            fetchSiteIcon(client, "https://example.com/") { tried += it.url; it.url.endsWith("big.png") }
        }

        assertEquals("https://www.example.com/big.png", icon?.url)
        assertEquals(listOf("https://www.example.com/touch.png", "https://www.example.com/big.png"), tried)
        val request = client.requests.single()
        assertEquals("https://example.com/", request.url)
        assertEquals(Request.CookiePolicy.OMIT, request.cookiePolicy)
        assertTrue(request.headers?.get("Accept").orEmpty().startsWith("text/html"))
    }

    @Test
    fun `a few linked icons are tried, then the favicon of the site the front page went to`() {
        val html = (1..5).joinToString("\n") { """<link rel="icon" href="/icon$it.png">""" }
        val client = FakeClient { page("https://www.example.com/home", html) }
        val tried = mutableListOf<String>()

        val icon = runBlocking { fetchSiteIcon(client, "https://example.com/") { tried += it.url; false } }

        assertNull(icon)
        assertEquals(
            listOf("icon1.png", "icon2.png", "icon3.png", "favicon.ico").map { "https://www.example.com/$it" },
            tried,
        )
    }

    @Test
    fun `an error page or a page that is no web page is not read, the site's favicon is tried`() {
        val html = """<link rel="icon" href="/denied.png">"""
        val denied = FakeClient { page("https://example.com/", html, status = 403) }
        val json = FakeClient { page("https://example.com/", html, type = "application/json") }

        listOf(denied, json).forEach { client ->
            val tried = mutableListOf<String>()
            runBlocking { fetchSiteIcon(client, "https://example.com/") { tried += it.url; true } }
            assertEquals(listOf("https://example.com/favicon.ico"), tried)
        }
    }

    @Test
    fun `a site that cannot be reached says so`() {
        val client = FakeClient { throw IOException("offline") }

        assertThrows(IOException::class.java) {
            runBlocking { fetchSiteIcon(client, "https://example.com/") { true } }
        }
    }

    private fun page(url: String, html: String, status: Int = 200, type: String = "text/html; charset=utf-8") =
        Response(url, status, MutableHeaders("Content-Type" to type), Response.Body(html.byteInputStream()))

    private class FakeClient(private val answer: (Request) -> Response) : Client() {
        val requests = mutableListOf<Request>()

        override fun fetch(request: Request): Response {
            requests += request
            return answer(request)
        }
    }

    /** A stream giving three bytes at a time, as a slow network can. */
    private class Trickle(private val bytes: ByteArray) : InputStream() {
        private var position = 0

        override fun read(): Int = if (position < bytes.size) bytes[position++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position >= bytes.size) return -1
            val count = minOf(len, 3, bytes.size - position)
            bytes.copyInto(b, off, position, position + count)
            position += count
            return count
        }
    }
}
