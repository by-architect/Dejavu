/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.content.ComponentCallbacks2
import io.mockk.mockk
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.SystemAction
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.EngineSession
import mozilla.components.lib.state.Middleware
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TabSleepMiddlewareTest {
    private val session: EngineSession = mockk(relaxed = true)

    /** The tabs put to sleep, which stop here instead of reaching the engine's middleware. */
    private val sleeping = mutableListOf<String>()

    private val store = BrowserStore(
        initialState = BrowserState(
            tabs = listOf("a", "b", "c", "d", "shown").mapIndexed { index, id ->
                createTab("https://$id.example/", id = id, engineSession = session, lastAccess = index + 1L, createdAt = 0L)
            },
            selectedTabId = "shown",
        ),
        middleware = listOf(recordSleeping(), TabSleepMiddleware()),
    )

    private fun recordSleeping(): Middleware<BrowserState, BrowserAction> = { _, next, action ->
        if (action is EngineAction.SuspendEngineSessionAction) sleeping += action.tabId else next(action)
    }

    @Test
    fun `awake tabs can reveal their page immediately but only for the selected tab`() {
        store.dispatch(ContentAction.UpdateFirstContentfulPaintStateAction("shown", true))
        store.dispatch(ContentAction.UpdateFirstContentfulPaintStateAction("b", true))

        assertTrue(store.state.canRevealTab("shown", hasPreview = true))
        assertFalse(store.state.canRevealTab("b", hasPreview = true))
        assertFalse(store.state.canRevealTab("missing", hasPreview = false))
    }

    @Test
    fun `sleeping regular and private tabs keep the preview until the new session paints`() {
        for (isPrivate in listOf(false, true)) {
            val tab = createTab("https://example.com", private = isPrivate, engineSession = session)
            val browser = BrowserStore(
                initialState = BrowserState(tabs = listOf(tab), selectedTabId = tab.id),
                middleware = listOf(TabSleepMiddleware()),
            )
            browser.dispatch(ContentAction.UpdateFirstContentfulPaintStateAction(tab.id, true))
            browser.dispatch(EngineAction.UnlinkEngineSessionAction(tab.id))
            assertFalse(browser.state.canRevealTab(tab.id, hasPreview = false))

            browser.dispatch(EngineAction.LinkEngineSessionAction(tab.id, mockk(relaxed = true)))
            assertFalse(browser.state.canRevealTab(tab.id, hasPreview = true))
            assertTrue(browser.state.canRevealTab(tab.id, hasPreview = false))

            browser.dispatch(ContentAction.UpdateFirstContentfulPaintStateAction(tab.id, true))
            assertTrue(browser.state.canRevealTab(tab.id, hasPreview = true))
        }
    }

    @Test
    fun `going to the home screen or another app leaves the tabs awake`() {
        store.dispatch(SystemAction.LowMemoryAction(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        store.dispatch(SystemAction.LowMemoryAction(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))

        assertEquals(emptyList<String>(), sleeping)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `when Android runs low on memory every tab but the most recent ones sleeps`() {
        store.dispatch(SystemAction.LowMemoryAction(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))

        assertEquals(listOf("b", "a"), sleeping)
    }

    @Test
    fun `closing Dejavu puts every tab but the most recent ones to sleep`() {
        TabSleepMiddleware.closed(store)

        assertEquals(listOf("b", "a"), sleeping)
    }
}
