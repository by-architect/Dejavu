/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import io.mockk.mockk
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.EngineSession
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.utils.Settings
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PageZoomTest {
    private val shown: EngineSession = mockk(relaxed = true)
    private val other: EngineSession = mockk(relaxed = true)
    private val page = createTab("https://example.org/a", id = "shown", engineSession = shown)
    private val sibling = createTab("http://EXAMPLE.org/b?query", id = "other", engineSession = other)
    private val state = BrowserState(tabs = listOf(page, sibling), selectedTabId = page.id)
    private val applied = mutableMapOf<EngineSession, Int>()
    private val preferences by lazy { Settings(testContext).preferences }

    private fun newZoom() =
        PageZoom(preferences, isTemporary = { it == "temporary" }) { session, percent ->
            applied[session] = percent
        }

    @Test
    fun `change affects the same host in both tabs, survives restart and resets without keeping the host`() {
        val zoom = newZoom()
        assertEquals(50, PageZoom.LEVELS.first())
        assertEquals(200, PageZoom.LEVELS.last())
        assertEquals(PageZoom.LEVELS, PageZoom.LEVELS.distinct().sorted())
        zoom.set(state, page, 50)
        assertEquals(mapOf(shown to 50, other to 50), applied)
        assertEquals(50, newZoom().percent(sibling))
        assertEquals(100, zoom.percent(createTab("https://news.example.org/")))
        zoom.set(state, sibling, 200)
        assertEquals(200, applied[shown])
        zoom.set(state, page, 100)
        assertEquals(100, newZoom().percent(sibling))
        assertTrue(preferences.all.keys.none { "example.org" in it })
    }

    @Test
    fun `navigation resets the previous site and a waking tab restores the destination zoom`() {
        val zoom = newZoom()
        zoom.set(state, page, 85)
        val sleeping = createTab("https://example.org/", id = "asleep")
        val store = BrowserStore(initialState = state.copy(tabs = listOf(page, sleeping)), middleware = listOf(zoom))

        store.dispatch(ContentAction.UpdateUrlAction(page.id, "https://other.org/"))
        assertEquals(100, applied[shown])
        zoom.set(store.state, page, 160)
        assertEquals(85, zoom.percent(page))
        store.dispatch(ContentAction.UpdateUrlAction(page.id, "https://example.org/again"))
        assertEquals(85, applied[shown])
        applied.clear()
        store.dispatch(EngineAction.LinkEngineSessionAction(sleeping.id, other))
        assertEquals(85, applied[other])
        store.dispatch(ContentAction.UpdateUrlAction(page.id, "about:blank"))
        assertEquals(100, applied[shown])
        assertNull(zoom.percent(createTab("about:config")))
    }

    @Test
    fun `private and temporary zoom is isolated and forgotten when the tab closes`() {
        val zoom = newZoom()
        val privateTab = createTab(page.content.url, id = "private", private = true)
        val temporaryTab = createTab(page.content.url, id = "temp", contextId = "temporary")
        val store =
            BrowserStore(
                initialState = state.copy(tabs = listOf(page, privateTab, temporaryTab)),
                middleware = listOf(zoom),
            )
        zoom.set(store.state, page, 130)
        zoom.set(store.state, privateTab, 70)
        zoom.set(store.state, temporaryTab, 145)
        assertEquals(70, zoom.percent(privateTab))
        assertEquals(145, zoom.percent(temporaryTab))
        assertEquals(130, newZoom().percent(page))
        assertEquals(100, newZoom().percent(privateTab))
        store.dispatch(TabListAction.RemoveAllPrivateTabsAction)
        assertEquals(100, zoom.percent(privateTab))
        assertEquals(145, zoom.percent(temporaryTab))
        store.dispatch(TabListAction.RemoveTabAction(temporaryTab.id))
        assertEquals(100, zoom.percent(temporaryTab))
    }

    @Test
    fun `clearing a domain clears its subdomains and leaves similarly named sites alone`() {
        val zoom = newZoom()
        val sub = createTab("https://news.example.org/", id = "news")
        val unrelated = createTab("https://anotherexample.org/", id = "another")
        val tabs = state.copy(tabs = listOf(page, sub, unrelated))
        tabs.tabs.forEach { zoom.set(tabs, it, 115) }
        zoom.clear(tabs, "EXAMPLE.org.")
        assertEquals(100, applied[shown])
        assertEquals(100, newZoom().percent(sub))
        assertEquals(115, newZoom().percent(unrelated))
        zoom.clear(tabs)
        assertEquals(100, newZoom().percent(unrelated))
    }
}
