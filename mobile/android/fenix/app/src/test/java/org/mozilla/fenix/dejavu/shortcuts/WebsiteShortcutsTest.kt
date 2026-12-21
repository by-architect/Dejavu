/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.shortcuts

import android.content.Intent
import androidx.core.net.toUri
import mozilla.components.browser.state.state.createTab
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.ExternalLinkChoice
import org.mozilla.fenix.dejavu.containers.ContainerPick
import org.mozilla.fenix.dejavu.workspaces.Workspace
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WebsiteShortcutsTest {
    private val workspaces = WorkspaceState(
        workspaces = listOf(
            Workspace(id = "home", name = "Home", createdAt = 0, updatedAt = 0),
            Workspace(id = "work", name = "Work", containerId = "work-container", createdAt = 0, updatedAt = 0),
        ),
        pins = emptyList(),
        activeWorkspaceId = "home",
        assignments = mapOf("bank" to "work"),
    )

    private fun shortcutIntent() = Intent(Intent.ACTION_VIEW, "https://bank.example/".toUri())
        .addCategory("mozilla.components.pwa.category.SHORTCUT")

    @After
    fun tearDown() {
        ExternalLinkChoice.consume()
    }

    @Test
    fun `a shortcut opens in the workspace and the container of the tab it was made from`() {
        val tab = createTab("https://bank.example/", id = "bank", contextId = "banking")
        val intent = WebsiteShortcuts.withPlaceOf(shortcutIntent(), tab, workspaces) { false }

        WebsiteShortcuts.openWhereMade(intent, workspaces)

        val choice = ExternalLinkChoice.consume()
        assertEquals("work", choice?.workspaceId)
        assertEquals(ContainerPick.Container("banking"), choice?.pick)
    }

    @Test
    fun `a shortcut of a tab without a container opens without one, and a temporary one in a new one`() {
        assertEquals(ContainerPick.NoContainer, WebsiteShortcuts.placeOf(null) { false })
        assertEquals(ContainerPick.Temporary, WebsiteShortcuts.placeOf("temp") { it == "temp" })
        assertEquals(ContainerPick.Container("c1"), WebsiteShortcuts.placeOf("c1") { false })
    }

    @Test
    fun `a shortcut whose workspace is gone, or one made before, opens like any link`() {
        val tab = createTab("https://bank.example/", id = "bank", contextId = "banking")
        val intent = WebsiteShortcuts.withPlaceOf(shortcutIntent(), tab, workspaces) { false }
        val withoutWork = workspaces.copy(workspaces = workspaces.workspaces.filter { it.id != "work" })

        WebsiteShortcuts.openWhereMade(intent, withoutWork)
        assertNull(ExternalLinkChoice.consume())

        WebsiteShortcuts.openWhereMade(shortcutIntent(), workspaces)
        assertNull(ExternalLinkChoice.consume())
    }

    @Test
    fun `only website shortcuts count as shortcuts`() {
        assertTrue(WebsiteShortcuts.isShortcut(shortcutIntent()))
        assertFalse(WebsiteShortcuts.isShortcut(Intent(Intent.ACTION_VIEW, "https://bank.example/".toUri())))
        val customTab = shortcutIntent()
            .putExtra("android.support.customtabs.extra.SESSION", null as android.os.Bundle?)
        assertFalse(WebsiteShortcuts.isShortcut(customTab))
    }
}
