/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import mozilla.components.browser.state.state.createTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.mozilla.fenix.dejavu.settings.TabSort
import org.mozilla.fenix.dejavu.workspaces.SplitView
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState

class HomeTabsTest {
    private val tab = createTab(url = "https://a.example/", id = "a", title = "A")

    private fun homeOf(vararg tabs: mozilla.components.browser.state.state.TabSessionState) = HomeTabs(tabs.toList())

    private val state = WorkspaceState(
        workspaces = emptyList(),
        pins = emptyList(),
        activeWorkspaceId = "home",
        assignments = emptyMap(),
    )
    private val tabs = listOf(
        tab.copy(id = "a", createdAt = 1L, lastAccess = 5L),
        tab.copy(id = "b", createdAt = 3L, lastAccess = 3L),
        tab.copy(id = "c", createdAt = 2L, lastAccess = 6L),
    )

    private fun List<TabLine>.ids() = map { line -> line.tabs.map { it.id } }

    @Test
    fun `sorting by opening or use puts the newest first and preserves manual order`() {
        assertEquals(listOf("b", "c", "a"), tabLines(tabs, state, TabSort.LAST_OPENED).ids().flatten())
        assertEquals(listOf("c", "a", "b"), tabLines(tabs, state, TabSort.LAST_USED).ids().flatten())
        assertEquals(listOf("a", "b", "c"), tabLines(tabs, state, TabSort.MANUAL).ids().flatten())
    }

    @Test
    fun `split rows use the more recent half without switching sides`() {
        val split = state.copy(splits = listOf(SplitView("pair", listOf("b", "c"))))
        val expected = listOf(listOf("b", "c"), listOf("a"))
        assertEquals(expected, tabLines(tabs, split, TabSort.LAST_OPENED).ids())
        assertEquals(expected, tabLines(tabs, split, TabSort.LAST_USED).ids())
    }

    @Test
    fun `ties in use time keep the existing order`() {
        val tied = tabs.map { it.copy(lastAccess = 0L) }
        assertEquals(listOf("a", "b", "c"), tabLines(tied, state, TabSort.LAST_USED).ids().flatten())
    }

    @Test
    fun `a new access time updates the home even when the title stays the same`() {
        val revisited = tab.copy(lastAccess = tab.lastAccess + 1)
        assertNotEquals(homeOf(tab), homeOf(revisited))
    }

    @Test
    fun `load progress and other tab state leave the list equal`() {
        val loading = tab.copy(content = tab.content.copy(progress = 40, loading = true))
        assertEquals(homeOf(tab), homeOf(loading))
        assertEquals(homeOf(tab).hashCode(), homeOf(loading).hashCode())
    }

    @Test
    fun `a new title or address makes the list differ`() {
        assertNotEquals(homeOf(tab), homeOf(tab.copy(content = tab.content.copy(title = "B"))))
        assertNotEquals(homeOf(tab), homeOf(tab.copy(content = tab.content.copy(url = "https://b.example/"))))
    }

    @Test
    fun `a container change makes the list differ`() {
        assertNotEquals(homeOf(tab), homeOf(tab.copy(contextId = "work")))
    }

    @Test
    fun `adding, removing or reordering tabs makes the list differ`() {
        val other = createTab(url = "https://b.example/", id = "b", title = "B")
        assertNotEquals(homeOf(tab), homeOf(tab, other))
        assertNotEquals(homeOf(tab, other), homeOf(other, tab))
    }
}
