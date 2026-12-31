/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.mockk
import mozilla.components.browser.state.state.createTab
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.support.test.robolectric.testContext
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.settings.DejavuSettings

@RunWith(AndroidJUnit4::class)
class AmoledPagesTest {
    private val settings = DejavuSettings.get(testContext)
    private val pages by lazy { AmoledPages(settings) }

    @Before
    @After
    fun clearSiteChoices() {
        settings.amoledDisabledHosts = emptySet()
    }

    private class Page(url: String, private: Boolean = false) : Port(mockk<EngineSession>()) {
        val tab = createTab(url, private = private, engineSession = engineSession)
        val messages = mutableListOf<Boolean>()

        override fun postMessage(message: JSONObject) {
            messages += message.getBoolean("enabled")
        }

        override fun senderUrl() = tab.content.url

        override fun name() = "dejavuAmoled"

        override fun disconnect() = Unit
    }

    private fun AmoledPages.connect(page: Page) =
        handler(page.tab.content.private).onPortConnected(page)

    @Test
    fun `only connected web pages in Pure black can be toggled`() {
        val page = Page("https://example.org/")
        pages.connect(page)
        assertNull(pages.enabledFor(page.tab))
        pages.setTheme(true)
        assertEquals(true, pages.enabledFor(page.tab))
        assertNull(pages.enabledFor(page.tab.copy(content = page.tab.content.copy(isPdf = true))))
        assertNull(
            pages.enabledFor(page.tab.copy(readerState = page.tab.readerState.copy(active = true)))
        )
        assertNull(
            pages.enabledFor(
                page.tab.copy(content = page.tab.content.copy(url = "https://other.org"))
            )
        )
        pages.setTheme(false)
        assertEquals(listOf(false, true, false), page.messages)
        pages.setTheme(true)
        pages.handler(false).onPortDisconnected(page)
        assertNull(pages.enabledFor(page.tab))
        val internal = Page("about:config")
        pages.connect(internal)
        assertTrue(internal.messages.isEmpty())
    }

    @Test
    fun `a site toggle reaches open tabs and survives a restart without affecting other hosts`() {
        val page = Page("https://www.example.org/path")
        val sibling = Page("http://example.org/page")
        val other = Page("https://other.example.org")
        pages.setTheme(true)
        listOf(page, sibling, other).forEach { pages.connect(it) }
        pages.toggle(page.tab)
        assertEquals(listOf(true, false), sibling.messages)
        assertEquals(listOf(true), other.messages)
        val restarted = AmoledPages(settings)
        restarted.setTheme(true)
        restarted.connect(sibling)
        assertEquals(false, restarted.enabledFor(sibling.tab))
        restarted.toggle(sibling.tab)
        assertEquals(true, restarted.enabledFor(sibling.tab))
    }

    @Test
    fun `private overrides stay in private browsing and expire after the last private tab`() {
        val normal = Page("https://example.org/")
        val first = Page("https://example.org/", private = true)
        val second = Page("https://www.example.org/", private = true)
        pages.setTheme(true)
        listOf(normal, first, second).forEach { pages.connect(it) }
        pages.toggle(normal.tab)
        assertFalse(first.messages.last())
        pages.toggle(first.tab)
        assertTrue(second.messages.last())
        assertFalse(normal.messages.last())
        pages.forgetClosedTabs(listOf(normal.tab, second.tab))
        assertNull(pages.enabledFor(first.tab))
        assertEquals(true, pages.enabledFor(second.tab))
        pages.forgetClosedTabs(listOf(normal.tab))
        pages.connect(first)
        assertFalse(first.messages.last())
        val restarted = AmoledPages(settings)
        restarted.setTheme(true)
        restarted.connect(first)
        assertFalse(first.messages.last())
    }
}
