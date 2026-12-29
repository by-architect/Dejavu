/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import io.mockk.clearMocks
import io.mockk.mockk
import io.mockk.verify
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.DefaultDesktopModeAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.state.recover.RecoverableTab
import mozilla.components.browser.state.state.recover.TabState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.EngineSession
import mozilla.components.lib.state.Middleware
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.utils.Settings
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DesktopModeMemoryTest {
    private val shownSession: EngineSession = mockk(relaxed = true)
    private val awakeSession: EngineSession = mockk(relaxed = true)

    private fun store(desktop: Boolean = false, sidebarMode: () -> Boolean? = { null }) = BrowserStore(
        initialState = BrowserState(
            tabs = listOf(
                createTab("https://shown.example/", id = "shown", engineSession = shownSession, desktopMode = desktop),
                createTab("https://awake.example/", id = "awake", engineSession = awakeSession, desktopMode = desktop),
                createTab("https://asleep.example/", id = "asleep", desktopMode = desktop),
                createTab("https://private.example/", id = "private", private = true, desktopMode = desktop),
            ),
            selectedTabId = "shown",
            desktopMode = desktop,
        ),
        middleware = listOf(DesktopModeMemory(sidebarMode, runOnMain = { it() }), stopEngineActions),
    )

    // The engine's own middleware would switch the tab's session; this test has no engine.
    private val stopEngineActions: Middleware<BrowserState, BrowserAction> = { _, next, action ->
        if (action !is EngineAction) next(action)
    }

    private fun BrowserStore.desktop(id: String) = state.findTab(id)!!.content.desktopMode

    @Test
    fun `following the sidebar is optional and uses the window layout even when the sidebar hides`() {
        val settings = Settings(testContext)
        settings.isVerticalTabsEnabled = true
        settings.isInLargeWindow = true
        assertNull(settings.sidebarDesktopMode)

        settings.followSidebarForDesktopSite = true
        settings.isVerticalTabsAutoHide = true
        assertEquals(true, settings.sidebarDesktopMode)
        settings.isInLargeWindow = false
        assertEquals(false, settings.sidebarDesktopMode)
        settings.isInLargeWindow = true
        settings.isVerticalTabsEnabled = false
        assertEquals(false, settings.sidebarDesktopMode)
        settings.followSidebarForDesktopSite = false
        assertNull(settings.sidebarDesktopMode)
    }

    @Test
    fun `unfolding wins over a late saved choice and folding restores mobile for current and new tabs`() {
        var sidebar = true
        val store = store { sidebar }
        store.dispatch(DefaultDesktopModeAction.DesktopModeUpdated(false))

        assertTrue(store.state.desktopMode)
        assertTrue(store.desktop("private"))
        verify(exactly = 1) { shownSession.toggleDesktopMode(true, true) }
        verify(exactly = 0) { awakeSession.toggleDesktopMode(true, true) }
        store.dispatch(ContentAction.UpdateTabDesktopMode("shown", true))
        store.dispatch(DefaultDesktopModeAction.DesktopModeUpdated(true))
        verify(exactly = 1) { shownSession.toggleDesktopMode(true, true) }

        sidebar = false
        store.dispatch(DefaultDesktopModeAction.DesktopModeUpdated(false))
        store.dispatch(TabListAction.AddTabAction(createTab("https://new.example/", id = "new")))
        assertFalse(store.state.desktopMode)
        assertFalse(store.desktop("asleep"))
        assertFalse(store.desktop("new"))
        verify(exactly = 1) { shownSession.toggleDesktopMode(false, true) }
    }

    @Test
    fun `restored tabs follow the sidebar until the saved manual choice takes over again`() {
        var sidebar: Boolean? = true
        val store = store { sidebar }
        store.dispatch(DefaultDesktopModeAction.DesktopModeUpdated(false))
        store.dispatch(
            TabListAction.RestoreAction(
                listOf(RecoverableTab(null, TabState(id = "restored", url = "https://example.org"))),
                restoreLocation = TabListAction.RestoreAction.RestoreLocation.BEGINNING,
            ),
        )
        assertTrue(store.desktop("restored"))

        sidebar = null
        store.dispatch(DefaultDesktopModeAction.DesktopModeUpdated(false))
        assertFalse(store.desktop("restored"))
        assertFalse(store.state.desktopMode)
        store.dispatch(EngineAction.ToggleDesktopModeAction("shown", enable = true))
        assertTrue(store.desktop("restored"))
    }

    @Test
    fun `switching a tab to the desktop site switches every tab and new tabs`() {
        val store = store()

        store.dispatch(EngineAction.ToggleDesktopModeAction("shown", enable = true))

        assertTrue(store.state.desktopMode)
        assertTrue(store.desktop("asleep"))
        assertTrue(store.desktop("private"))
        // The awake tab asks for desktop pages from now on, without loading its page again yet.
        verify(exactly = 1) { awakeSession.toggleDesktopMode(true, false) }
        verify(exactly = 0) { awakeSession.toggleDesktopMode(true, true) }
        // The tab switched reloads by itself, through the engine.
        verify(exactly = 0) { shownSession.toggleDesktopMode(any(), any()) }

        store.dispatch(TabListAction.AddTabAction(createTab("https://new.example/", id = "new")))
        assertTrue(store.desktop("new"))
    }

    @Test
    fun `an awake tab shows its page in the new mode once it is shown`() {
        val store = store()
        store.dispatch(EngineAction.ToggleDesktopModeAction("shown", enable = true))
        clearMocks(awakeSession)

        store.dispatch(TabListAction.SelectTabAction("awake"))
        verify(exactly = 1) { awakeSession.toggleDesktopMode(true, true) }

        // Only once: showing it again later does not load it again.
        store.dispatch(TabListAction.SelectTabAction("shown"))
        store.dispatch(TabListAction.SelectTabAction("awake"))
        verify(exactly = 1) { awakeSession.toggleDesktopMode(true, true) }
    }

    @Test
    fun `going back to the mobile site follows everywhere too`() {
        val store = store(desktop = true)

        store.dispatch(EngineAction.ToggleDesktopModeAction("shown", enable = false))

        assertFalse(store.state.desktopMode)
        assertFalse(store.desktop("asleep"))
        verify { awakeSession.toggleDesktopMode(false, false) }
        store.dispatch(TabListAction.AddTabAction(createTab("https://new.example/", id = "new")))
        assertFalse(store.desktop("new"))
    }

    @Test
    fun `turning on the desktop site in the settings switches the tabs, the shown one at once`() {
        val store = store()

        store.dispatch(DefaultDesktopModeAction.ToggleDesktopMode)

        assertTrue(store.state.desktopMode)
        assertTrue(store.desktop("asleep"))
        verify { awakeSession.toggleDesktopMode(true, false) }
        verify { shownSession.toggleDesktopMode(true, false) }
        verify { shownSession.toggleDesktopMode(true, true) }
    }

    @Test
    fun `a tab opened from another one takes its mode`() {
        val store = store()
        store.dispatch(EngineAction.ToggleDesktopModeAction("shown", enable = true))
        // A tab switched back on its own, then opening a link in a new tab from it.
        store.dispatch(EngineAction.ToggleDesktopModeAction("awake", enable = false))
        assertFalse(store.state.desktopMode)

        val popUp: EngineSession = mockk(relaxed = true)
        store.dispatch(TabListAction.AddTabAction(createTab("https://child.example/", id = "child", parentId = "awake")))
        store.dispatch(
            TabListAction.AddTabAction(
                createTab("https://popup.example/", id = "popup", parentId = "shown", engineSession = popUp),
            ),
        )

        assertFalse(store.desktop("child"))
        assertEquals(store.desktop("shown"), store.desktop("popup"))
    }

    @Test
    fun `tabs opened again open in the last mode`() {
        val store = store(desktop = true)

        store.dispatch(
            TabListAction.AddMultipleTabsAction(
                listOf(createTab("https://a.example/", id = "a"), createTab("https://b.example/", id = "b")),
            ),
        )

        assertTrue(store.desktop("a"))
        assertTrue(store.desktop("b"))
    }
}
