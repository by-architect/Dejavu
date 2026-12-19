/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.fenix.dejavu.workspaces.MAX_ESSENTIALS
import org.mozilla.fenix.dejavu.workspaces.StarterWorkspaces
import org.mozilla.fenix.dejavu.workspaces.SyncedDevice
import org.mozilla.fenix.dejavu.workspaces.Workspace
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState
import org.mozilla.fenix.dejavu.workspaces.withoutStarters

class BrowserTabImportTest {
    private val home = Workspace("home", "Home", createdAt = 1L, updatedAt = 1L)
    private val empty = WorkspaceState(listOf(home), emptyList(), home.id, mapOf("open" to home.id))
    private val starters = StarterWorkspaces.around(empty, home, "Work", "Tools", 2L)
    private val links = (1..MAX_ESSENTIALS + 2).map { BrowserLink("https://example.com/$it", "Page $it") }

    private fun plan(state: WorkspaceState, perContainer: Boolean = false) =
        checkNotNull(BrowserTabImport.prepare(state, perContainer, emptySet()))

    @Test
    fun `previewing or importing nothing leaves all the starter items alone`() {
        val preview = plan(starters)

        assertTrue(preview.replacesStarters)
        assertEquals(MAX_ESSENTIALS, preview.room)
        assertEquals(links, preview.newLinks(links))
        assertSame(starters, preview.add(emptyList(), toEssentials = true).first)
        assertEquals(StarterWorkspaces.Essentials.size, starters.essentials.size)
    }

    @Test
    fun `the first import replaces only the starter pins and essentials and pins the overflow`() {
        val (result, count) = plan(starters).add(links, toEssentials = true)

        assertEquals(links.size, count)
        assertEquals(links.map { it.url }, result.pins.map { it.url })
        assertEquals(MAX_ESSENTIALS, result.essentials.size)
        assertTrue(result.essentials.all { it.workspaceId == null })
        assertEquals(links.takeLast(2).map { it.title }, result.children(home.id, null).map { it.title })
        assertEquals(starters.workspaces, result.workspaces)
        assertEquals(starters.assignments, result.assignments)
        assertEquals(setOf(starters.workspaces.last().id), result.starters)
        assertEquals(result.pins, result.withoutStarters().pins)
        assertTrue(result.pins.all { it.tabId == null })
        assertEquals(links.size, result.pins.map { it.id }.toSet().size)
    }

    @Test
    fun `choosing pins keeps the selected links out of essentials even for an original starter address`() {
        val example = BrowserLink(StarterWorkspaces.Essentials.first().url, "My video site")
        val selected = listOf(links.last(), example)

        val (result, count) = plan(starters).add(selected, toEssentials = false)

        assertEquals(2, count)
        assertTrue(result.essentials.isEmpty())
        assertEquals(selected.map { it.title }, result.children(home.id, null).map { it.title })
        assertFalse(plan(result).replacesStarters)
        assertSame(result, plan(result).add(selected, toEssentials = true).first)
    }

    @Test
    fun `later imports keep renamed starters, edited folders and personal tabs and skip duplicates`() {
        val edited = starters.copy(pins = starters.pins.map {
            if (it.isFolder || it == starters.essentials.first()) it.copy(title = "Mine", updatedAt = 3L) else it
        })
        val withMine = plan(edited).add(links.take(1), toEssentials = false).first
        val (result, count) = plan(withMine).add(links, toEssentials = true)

        assertEquals(links.size - 1, count)
        assertEquals("Mine", result.essentials.first().title)
        assertEquals(MAX_ESSENTIALS, result.essentials.size)
        val folder = result.pins.single { it.isFolder }
        assertEquals("Mine", folder.title)
        assertEquals(StarterWorkspaces.Tools.size, result.children(home.id, folder.id).size)
        assertEquals(withMine.pins.last(), result.pins.single { it.url == links.first().url })
        assertTrue(plan(result).newLinks(links).isEmpty())
    }

    @Test
    fun `each container can have its own essentials and new pins use the active workspace container`() {
        val filled = plan(starters).add(links.take(MAX_ESSENTIALS), toEssentials = true).first
        val work = filled.workspaces.last()
        val active = filled.copy(activeWorkspaceId = work.id)

        assertEquals(0, plan(active).room)
        val separate = plan(active, perContainer = true)
        assertEquals(MAX_ESSENTIALS, separate.room)
        val result = separate.add(links, toEssentials = true).first
        assertEquals(MAX_ESSENTIALS, result.essentialsFor(work.containerId, perContainer = true).size)
        assertTrue(result.pins.takeLast(links.size).all { it.containerId == work.containerId })
        assertEquals(2, result.children(work.id, null).size)
    }

    @Test
    fun `locked and device workspaces cannot receive imports`() {
        val locked = empty.copy(workspaces = listOf(home.copy(locked = true)))
        val device = empty.copy(workspaces = listOf(home.copy(device = SyncedDevice.DESKTOP)))

        assertNull(BrowserTabImport.prepare(locked, false, emptySet()))
        assertNull(BrowserTabImport.prepare(device, false, emptySet()))
        assertEquals(home.id, BrowserTabImport.prepare(locked, false, setOf(home.id))?.workspace?.id)
    }
}
