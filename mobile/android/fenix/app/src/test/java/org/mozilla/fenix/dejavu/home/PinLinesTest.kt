/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.fenix.dejavu.workspaces.PinKind
import org.mozilla.fenix.dejavu.workspaces.PinnedItem
import org.mozilla.fenix.dejavu.workspaces.PinnedSplit
import org.mozilla.fenix.dejavu.workspaces.SplitOrientation
import org.mozilla.fenix.dejavu.workspaces.SplitView
import org.mozilla.fenix.dejavu.workspaces.Workspace
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState

class PinLinesTest {
    private fun pin(id: String, tabId: String? = "tab-$id", parentId: String? = null, kind: PinKind = PinKind.TAB) =
        PinnedItem(
            id = id,
            workspaceId = "workspace",
            parentId = parentId,
            kind = kind,
            title = id,
            url = "https://$id.example/".takeIf { kind == PinKind.TAB },
            tabId = tabId.takeIf { kind == PinKind.TAB },
            createdAt = 1L,
            updatedAt = 1L,
        )

    private fun List<PinLine>.ids() = map { line -> line.entries.map { it.item.id } }

    private fun lines(
        pins: List<PinnedItem>,
        vararg splits: Pair<String, String>,
        zenSplits: List<PinnedSplit> = emptyList(),
        collapsed: Boolean = false,
    ): List<PinLine> {
        val state = WorkspaceState(
            workspaces = listOf(Workspace(id = "workspace", name = "Workspace", createdAt = 1L, updatedAt = 1L)),
            pins = pins,
            activeWorkspaceId = "workspace",
            assignments = emptyMap(),
            splits = splits.mapIndexed { index, (first, second) -> SplitView("split$index", listOf(first, second)) },
            pinnedSplits = zenSplits,
        )
        return pinLines(state, "workspace", collapsed)
    }

    private fun clearRow(
        visiblePins: Boolean = false,
        tabs: Boolean = false,
        data: Boolean = false,
        clearingTabs: Boolean = false,
        clearingData: Boolean = false,
        selecting: Boolean = false,
    ) = ClearRowState(visiblePins, tabs, data, clearingTabs, clearingData, selecting)

    @Test
    fun `the header is the parent of top level pins and folders and split rows keep their folder depth`() {
        val pins = listOf(
            pin("top"),
            pin("folder", kind = PinKind.FOLDER),
            pin("a", parentId = "folder"),
            pin("b", parentId = "folder"),
        )

        assertEquals(listOf(1, 1, 2), lines(pins, "tab-a" to "tab-b").map { it.displayDepth })
    }

    @Test
    fun `Clear rounds off the pinned section only when both it and the pins are visible`() {
        assertTrue(clearRow(visiblePins = true, tabs = true).inPinnedSection)
        assertTrue(clearRow(visiblePins = true, data = true).inPinnedSection)
        assertFalse(clearRow(visiblePins = true).inPinnedSection)
        assertFalse(clearRow(visiblePins = true, tabs = true, selecting = true).inPinnedSection)
        assertFalse(clearRow(tabs = true).inPinnedSection)
    }

    @Test
    fun `Clear still targets unpinned tabs before data without visible pins`() {
        val tabs = clearRow(tabs = true, data = true)
        assertTrue(tabs.showClear)
        assertTrue(tabs.clearTabs)
        val data = clearRow(data = true)
        assertTrue(data.showClear)
        assertFalse(data.clearTabs)
        assertFalse(clearRow(tabs = true, selecting = true).showClear)
        assertFalse(clearRow().showClear)
    }

    @Test
    fun `Clear keeps its target while tabs or data are being cleared`() {
        val tabs = clearRow(visiblePins = true, clearingTabs = true, data = true)
        assertTrue(tabs.clearing && tabs.inPinnedSection && tabs.clearTabs)
        val data = clearRow(clearingData = true)
        assertTrue(data.clearing && data.showClear)
        assertFalse(data.clearTabs)
    }

    @Test
    fun `folded pins count awake tabs even inside folded folders`() {
        val pins = listOf(
            pin("folder", kind = PinKind.FOLDER).copy(collapsed = true),
            pin("inside", parentId = "folder"),
            pin("outside"),
            pin("sleeping"),
            pin("closed", tabId = null),
        )
        val awake = setOf("tab-inside", "tab-outside", "unpinned")

        assertEquals(2, pins.awakeTabCount(awake))
        assertEquals(1, pins.awakeTabCount(awake, setOf("inside")))
    }

    @Test
    fun `folded pins have no count when all pinned tabs are asleep or closed`() {
        val pins = listOf(pin("sleeping"), pin("closed", tabId = null))

        assertEquals(0, pins.awakeTabCount(emptySet()))
        assertEquals(0, pins.awakeTabCount(setOf("unpinned")))
    }

    @Test
    fun `folding hides all rows and reopening preserves closed folders and split pins`() {
        val pins = listOf(
            pin("folder", kind = PinKind.FOLDER).copy(collapsed = true),
            pin("child", parentId = "folder"),
            pin("a"),
            pin("b"),
        )
        assertTrue(lines(pins, "tab-a" to "tab-b", collapsed = true).isEmpty())
        assertEquals(listOf(listOf("folder"), listOf("a", "b")), lines(pins, "tab-a" to "tab-b").ids())
    }

    @Test
    fun `two split pinned tabs share one row, where the first one is`() {
        val pins = listOf(pin("a"), pin("x"), pin("b"), pin("c"))

        assertEquals(listOf(listOf("a", "b"), listOf("x"), listOf("c")), lines(pins, "tab-b" to "tab-a").ids())
    }

    @Test
    fun `the pinned tabs of a split view synced from Zen share one row, even while their tabs are closed`() {
        val pins = listOf(pin("a", tabId = null), pin("x"), pin("b", tabId = null))
        val zen = PinnedSplit("zen", listOf("b", "a"), SplitOrientation.SIDE_BY_SIDE)

        assertEquals(listOf(listOf("a", "b"), listOf("x")), lines(pins, zenSplits = listOf(zen)).ids())
    }

    @Test
    fun `split pinned tabs in different folders keep rows of their own`() {
        val pins = listOf(pin("folder", kind = PinKind.FOLDER), pin("a", parentId = "folder"), pin("b"))

        assertEquals(listOf(listOf("folder"), listOf("a"), listOf("b")), lines(pins, "tab-a" to "tab-b").ids())
    }

    @Test
    fun `split pinned tabs inside the same folder share a row there`() {
        val pins = listOf(pin("folder", kind = PinKind.FOLDER), pin("a", parentId = "folder"), pin("b", parentId = "folder"))

        assertEquals(listOf(listOf("folder"), listOf("a", "b")), lines(pins, "tab-a" to "tab-b").ids())
    }

    @Test
    fun `a pinned tab split with a tab that is not pinned keeps its own row`() {
        val pins = listOf(pin("a"), pin("b"), pin("closed", tabId = null))

        assertEquals(listOf(listOf("a"), listOf("b"), listOf("closed")), lines(pins, "tab-a" to "unpinned").ids())
    }
}
