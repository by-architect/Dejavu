/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.history.HistoryItem
import mozilla.components.support.base.utils.MAX_URI_LENGTH
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
class HtmlFilesTest {
    private val longPage = "<p>${"x".repeat(MAX_URI_LENGTH)}</p>".toByteArray()

    @Test
    fun `HTML files open, other files are left to the other intent processors`() {
        assertEquals("text/html", htmlType("text/html"))
        assertEquals("text/html", htmlType("Text/HTML; charset=windows-1251"))
        assertEquals("application/xhtml+xml", htmlType("application/xhtml+xml"))
        assertNull(htmlType("application/pdf"))
        assertNull(htmlType("text/plain"))
        assertNull(htmlType(null))
    }

    @Test
    fun `the data address holds the whole file, says UTF-8 for UTF-8 files and carries the file's name`() {
        val page = "<title>Café</title>".toByteArray()

        val url = htmlDataUrl(page, "text/html", "My page é.html")

        assertTrue(url.startsWith("data:text/html;charset=utf-8;name=My%20page%20%C3%A9.html;base64,"))
        assertArrayEquals(page, Base64.getDecoder().decode(url.substringAfter(",")))
    }

    @Test
    fun `a file in another charset keeps the charset its page names`() {
        val windows1251 = byteArrayOf(0x3C, 0x70, 0x3E, 0xCF.toByte(), 0xF0.toByte(), 0xE8.toByte())

        val url = htmlDataUrl(windows1251, "application/xhtml+xml", null)

        assertTrue(url.startsWith("data:application/xhtml+xml;base64,"))
    }

    @Test
    fun `only data addresses longer than the address bar takes are made short`() {
        val long = htmlDataUrl(longPage, "text/html", "page.html")
        val longWeb = "https://example.com/?q=${"x".repeat(MAX_URI_LENGTH)}"

        assertEquals("data:text/html;charset=utf-8;name=page.html;base64,…", shortDataUrl(long))
        assertEquals("data:text/html;base64,PHA+", shortDataUrl("data:text/html;base64,PHA+"))
        assertEquals(longWeb, shortDataUrl(longWeb))
    }

    @Test
    fun `the browser's state keeps a long data address short, the page's history too`() {
        val store = BrowserStore(middleware = listOf(LongDataUrlMiddleware()))
        val long = htmlDataUrl(longPage, "text/html", "page.html")
        store.dispatch(TabListAction.AddTabAction(createTab("about:blank", id = "file")))

        store.dispatch(ContentAction.UpdateUrlAction("file", long))
        store.dispatch(
            ContentAction.UpdateHistoryStateAction(
                "file",
                listOf(HistoryItem("Search", "https://search.example/"), HistoryItem("Page", long)),
                currentIndex = 1,
            ),
        )

        val content = store.state.tabs.single().content
        assertEquals(shortDataUrl(long), content.url)
        assertEquals(
            listOf("https://search.example/", shortDataUrl(long)),
            content.history.items.map { it.uri },
        )
    }

    @Test
    fun `other addresses reach the browser's state as they are`() {
        val store = BrowserStore(middleware = listOf(LongDataUrlMiddleware()))
        store.dispatch(TabListAction.AddTabAction(createTab("about:blank", id = "page")))

        store.dispatch(ContentAction.UpdateUrlAction("page", "https://example.com/"))

        assertEquals("https://example.com/", store.state.tabs.single().content.url)
    }
}
