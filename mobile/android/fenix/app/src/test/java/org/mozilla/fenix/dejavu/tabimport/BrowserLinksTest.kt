/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserLinksTest {
    @Test
    fun `a browser bookmarks export preserves order, titles and escaped links across folders`() {
        val html = """
            <!DOCTYPE NETSCAPE-Bookmark-file-1>
            <TITLE>Bookmarks</TITLE>
            <DL><p>
                <DT><H3 PERSONAL_TOOLBAR_FOLDER="true">Favorites</H3>
                <DL><p>
                    <DT><A HREF="https://example.com/?a=1&amp;b=2" ADD_DATE="123">One &amp; Two</A>
                    <DT><A HREF="javascript:alert(1)">Bookmarklet</A>
                </DL><p>
                <DT><a href='http://another.org/path'>Another</a>
                <DT><a href="https://empty.org"></a>
                <DT><a href="https://empty.org/#top">Duplicate</a>
            </DL><p>
        """.trimIndent()

        assertEquals(
            listOf(
                BrowserLink("https://example.com/?a=1&b=2", "One & Two"),
                BrowserLink("http://another.org/path", "Another"),
                BrowserLink("https://empty.org", "empty.org"),
            ),
            BrowserLinks.fromFile(html.byteInputStream()),
        )
    }

    @Test
    fun `tabs copied together or listed in a text file are imported once per page`() {
        val text = "First\nHTTPS://Example.com/Page\n\nhttp://two.org/ https://example.com/Page/#title\n" +
            "A third (https://three.org/path?q=test)."
        val links = BrowserLinks.fromText(text)

        assertEquals(
            listOf("https://example.com/Page", "http://two.org/", "https://three.org/path?q=test"),
            links.map { it.url },
        )
        assertEquals(links, BrowserLinks.fromFile(("\uFEFF" + text).byteInputStream()))
    }

    @Test
    fun `international domains keep their paths and angle brackets can wrap links`() {
        val text = "<https://bücher.example:8443/Über?title=Read%20More>\nhttps://example.org:badé"

        val link = BrowserLinks.fromFile(text.byteInputStream())!!.single()

        assertEquals("https://xn--bcher-kva.example:8443/Über?title=Read%20More", link.url)
    }

    @Test
    fun `internal pages, local files, incomplete links and embedded credentials are ignored`() {
        val text = "javascript:https://example.com data:text/plain,https://example.com about:home " +
            "file:///sdcard/test content://example.com chrome://newtab https:// https:///no-host " +
            "https://name:pass@example.com https://example.com:80000"

        assertTrue(BrowserLinks.fromText(text).isEmpty())
        assertTrue(BrowserLinks.fromFile("<a href='file:///test'>https://wrong.org</a>".byteInputStream())!!.isEmpty())
    }

    @Test
    fun `a file too large to read never imports a partial list`() {
        val bytes = ByteArray(8 * 1024 * 1024 + 1)
        "https://example.com\n".toByteArray().copyInto(bytes)

        assertNull(BrowserLinks.fromFile(bytes.inputStream()))
    }
}
