/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.launch
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.DefaultDesktopModeAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.concept.engine.EngineSession
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store
import org.mozilla.fenix.browser.desktopmode.DefaultDesktopModeRepository
import org.mozilla.fenix.ext.components

internal fun Context.applySidebarDesktopMode(previous: Boolean?) {
    val app = applicationContext
    val components = app.components
    val desktop = components.settings.sidebarDesktopMode
    if (previous == desktop) return
    val store = components.core.store
    if (desktop != null) {
        store.dispatch(DefaultDesktopModeAction.DesktopModeUpdated(desktop))
    } else {
        components.applicationScope.launch {
            val manual = DefaultDesktopModeRepository(app).getDesktopBrowsingEnabled()
            store.dispatch(DefaultDesktopModeAction.DesktopModeUpdated(manual))
        }
    }
}

/**
 * Desktop mode follows the user's last choice everywhere (#295): switching a tab to the desktop or the mobile site
 * switches every other tab too, and new tabs open in it. That choice is Firefox's "Always request desktop site", so it
 * also stays after a restart, and switching that setting switches the tabs too.
 *
 * Other tabs switch without loading anything: a sleeping tab wakes in the new mode, and an awake one asks for the new
 * mode from its next page on, and reloads in it once it is shown, so their pages are not all loaded at once. A tab
 * opened from another one, like a link opened in a new tab or a pop-up, takes that tab's mode. A pop-up comes with an
 * engine session made in the mobile mode, which is switched too.
 *
 * Actions run on the thread that dispatched them, which may not be the main one; engine sessions are only touched on
 * the main thread.
 */
internal class DesktopModeMemory(
    private val sidebarMode: () -> Boolean? = { null },
    private val runOnMain: (() -> Unit) -> Unit = { Handler(Looper.getMainLooper()).post(it) },
) : Middleware<BrowserState, BrowserAction> {
    // The awake tabs that switched while they were not shown, and reload in their mode once they are.
    private val waitingForReload = mutableSetOf<String>()

    // Set while this switches the default itself, so that switch is not followed a second time.
    private var following = false
    private var followingSidebar = false

    override fun invoke(
        store: Store<BrowserState, BrowserAction>,
        next: (BrowserAction) -> Unit,
        action: BrowserAction,
    ) {
        when (action) {
            is TabListAction.AddTabAction -> {
                val tab = action.tab
                val desktop = modeFor(store.state, tab)
                next(if (tab.content.desktopMode == desktop) action else action.copy(tab = tab.inMode(desktop)))
                val session = tab.engineState.engineSession
                if (session != null && desktop) runOnMain { session.toggleDesktopMode(enable = true, reload = true) }
            }
            is TabListAction.AddMultipleTabsAction -> {
                // Tabs opened again, from a backup, sync or closed tabs, have no page yet and open in the last mode.
                val desktop = store.state.desktopMode
                val tabs = action.tabs.map { if (it.engineState.engineSession == null) it.inMode(desktop) else it }
                next(action.copy(tabs = tabs))
            }
            is EngineAction.ToggleDesktopModeAction -> {
                next(action)
                follow(store, action.enable, switched = action.tabId)
            }
            is DefaultDesktopModeAction.ToggleDesktopMode -> {
                next(action)
                if (!following) follow(store, store.state.desktopMode, switched = null)
            }
            is DefaultDesktopModeAction.DesktopModeUpdated -> {
                // The saved manual choice can arrive after the first window size. Leave that choice on disk.
                val desktop = sidebarMode()
                next(if (desktop == null) action else action.copy(newValue = desktop))
                if (desktop != null || followingSidebar) follow(store, store.state.desktopMode, switched = null)
                followingSidebar = desktop != null
            }
            is TabListAction.RestoreAction -> {
                next(action)
                if (sidebarMode() != null) follow(store, store.state.desktopMode, switched = null)
            }
            is TabListAction.SelectTabAction -> {
                next(action)
                reloadIfWaiting(store, action.tabId)
            }
            is TabListAction.RemoveTabAction -> {
                waitingForReload.remove(action.tabId)
                next(action)
            }
            else -> next(action)
        }
    }

    /** The mode [tab] opens in: the one of the tab it was opened from, or else the last one chosen. */
    private fun modeFor(state: BrowserState, tab: TabSessionState): Boolean =
        tab.parentId?.let { state.findTab(it) }?.content?.desktopMode ?: state.desktopMode

    /**
     * Puts every tab but the one [switched] in the [desktop] mode, and makes it the mode of new tabs and of Firefox's
     * setting.
     */
    private fun follow(store: Store<BrowserState, BrowserAction>, desktop: Boolean, switched: String?) {
        if (store.state.desktopMode != desktop) {
            following = true
            try {
                store.dispatch(DefaultDesktopModeAction.ToggleDesktopMode)
            } finally {
                following = false
            }
        }
        store.state.tabs.filter { it.id != switched && it.content.desktopMode != desktop }.forEach { tab ->
            val session = tab.engineState.engineSession
            if (session == null) {
                store.dispatch(ContentAction.UpdateTabDesktopMode(tab.id, desktop))
            } else {
                waitingForReload += tab.id
                // The session tells the store its new mode once it switched.
                runOnMain { session.toggleDesktopMode(enable = desktop, reload = false) }
            }
        }
        store.state.selectedTabId?.takeIf { it != switched }?.let { reloadIfWaiting(store, it) }
    }

    private fun reloadIfWaiting(store: Store<BrowserState, BrowserAction>, tabId: String) {
        if (!waitingForReload.remove(tabId)) return
        val tab = store.state.findTab(tabId) ?: return
        val session: EngineSession = tab.engineState.engineSession ?: return
        val desktop = store.state.desktopMode
        runOnMain { session.toggleDesktopMode(enable = desktop, reload = true) }
    }

    private fun TabSessionState.inMode(desktop: Boolean): TabSessionState =
        if (content.desktopMode == desktop) this else copy(content = content.copy(desktopMode = desktop))
}
