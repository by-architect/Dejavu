/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.WebExtensionState
import mozilla.components.browser.state.state.createTab
import mozilla.components.concept.engine.webextension.WebExtensionBrowserAction
import mozilla.components.feature.addons.Addon
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mozilla.fenix.components.menu.store.MenuAction
import org.mozilla.fenix.dejavu.menu.dejavuExtensionActions
import org.mozilla.fenix.dejavu.menu.menuAction

class ExtensionsWithoutTabTest {
    private val uBlockOrigin =
        WebExtensionState(
            id = "uBlock0@raymondhill.net",
            name = "uBlock Origin",
            browserAction =
                WebExtensionBrowserAction(
                    title = "uBlock Origin",
                    enabled = true,
                    loadIcon = { null },
                    badgeText = "",
                    badgeTextColor = 0,
                    badgeBackgroundColor = 0,
                    onClick = {},
                ),
        )

    private suspend fun listedExtensions(state: BrowserState) =
        flowOf(state).dejavuExtensionActions(iconSize = 24).first()

    private suspend fun listedWithoutTab() =
        listedExtensions(BrowserState(extensions = mapOf(uBlockOrigin.id to uBlockOrigin)))

    @Test
    fun `with no tab open, as after a fresh install, the extensions are listed`() = runTest {
        assertEquals(listOf("uBlock Origin"), listedWithoutTab().map { it.label })
    }

    @Test
    fun `a private tab still leaves out the extensions that are not allowed in private tabs`() = runTest {
        val tab = createTab("https://example.org", id = "tab", private = true)
        val state =
            BrowserState(
                tabs = listOf(tab),
                selectedTabId = tab.id,
                extensions = mapOf(uBlockOrigin.id to uBlockOrigin),
            )

        assertEquals(emptyList<String>(), listedExtensions(state).map { it.label })
    }

    @Test
    fun `with no tab open, an extension opens its page among the installed extensions`() = runTest {
        val addon = Addon(id = uBlockOrigin.id)

        val action = listedWithoutTab().single().menuAction(hasTab = false, addons = listOf(addon))

        assertEquals(MenuAction.Navigate.InstalledAddonDetails(addon), action)
    }

    @Test
    fun `while the installed extensions are still loading, an extension opens the list of extensions`() = runTest {
        val action = listedWithoutTab().single().menuAction(hasTab = false, addons = emptyList())

        assertEquals(MenuAction.Navigate.ManageExtensions, action)
    }

    @Test
    fun `with a tab open, the extension runs its browser action`() = runTest {
        val tab = createTab("https://example.org", id = "tab")
        val state = BrowserState(
            tabs = listOf(tab),
            selectedTabId = tab.id,
            extensions = mapOf(uBlockOrigin.id to uBlockOrigin),
        )

        val action = listedExtensions(state).single().menuAction(hasTab = true, addons = emptyList())

        assertEquals(MenuAction.WebExtensionActionClicked(uBlockOrigin.id, isPageAction = false), action)
    }
}
