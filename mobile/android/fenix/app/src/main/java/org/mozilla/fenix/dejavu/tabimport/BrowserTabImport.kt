/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import java.util.UUID
import org.mozilla.fenix.dejavu.workspaces.MAX_ESSENTIALS
import org.mozilla.fenix.dejavu.workspaces.PinKind
import org.mozilla.fenix.dejavu.workspaces.PinnedItem
import org.mozilla.fenix.dejavu.workspaces.Workspace
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState
import org.mozilla.fenix.dejavu.workspaces.pageKey
import org.mozilla.fenix.dejavu.workspaces.withoutStarterPins

/** The preview and the confirmed import use the same available places and duplicate checks. */
internal class BrowserTabImport private constructor(
    private val original: WorkspaceState,
    val workspace: Workspace,
    perContainer: Boolean,
) {
    private val base = original.withoutStarterPins()
    private val essentials = base.essentialsFor(workspace.containerId, perContainer)
    private val existing = (essentials + base.pins.filter { it.workspaceId == workspace.id })
        .mapNotNullTo(mutableSetOf()) { it.url?.let(::pageKey) }

    val room = (MAX_ESSENTIALS - essentials.size).coerceAtLeast(0)
    val replacesStarters = original.pins.size != base.pins.size

    fun newLinks(links: List<BrowserLink>): List<BrowserLink> = links.filterNot { pageKey(it.url) in existing }

    fun add(links: List<BrowserLink>, toEssentials: Boolean): Pair<WorkspaceState, Int> {
        val fresh = newLinks(links)
        if (fresh.isEmpty()) return original to 0
        val now = System.currentTimeMillis()
        val added = fresh.mapIndexed { index, link ->
            val essential = toEssentials && index < room
            PinnedItem(
                id = UUID.randomUUID().toString(),
                workspaceId = if (essential) null else workspace.id,
                parentId = null,
                kind = PinKind.TAB,
                title = link.title,
                url = link.url,
                containerId = workspace.containerId,
                essential = essential,
                createdAt = now,
                updatedAt = now,
            )
        }
        return base.copy(pins = base.pins + added) to added.size
    }

    companion object {
        fun prepare(state: WorkspaceState, perContainer: Boolean, unlocked: Set<String>): BrowserTabImport? {
            val workspace = state.activeWorkspace ?: return null
            if (workspace.device != null || workspace.locked && workspace.id !in unlocked) return null
            return BrowserTabImport(state, workspace, perContainer)
        }
    }
}
