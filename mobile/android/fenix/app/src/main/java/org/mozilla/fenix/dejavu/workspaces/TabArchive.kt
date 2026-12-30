/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.workspaces

import android.content.Context
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import org.mozilla.fenix.R

/** Closed pins in a dated folder inside each workspace's archive. */
internal class TabArchive(context: Context, private val now: Long = System.currentTimeMillis()) {
    private val title = context.getString(R.string.dejavu_archived_tabs)
    private val day = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    private val date =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(context.resources.configuration.locales[0])
            .format(day)
    val path = listOf(context.getString(R.string.dejavu_settings_pinned_tabs), title, date).joinToString(" › ")

    fun addTo(state: WorkspaceState, sources: List<PinSource>): WorkspaceState {
        val pins = state.pins.toMutableList()
        val archived = pins.mapNotNullTo(HashSet()) { it.archiveKey }
        val byWorkspace = sources.groupBy { state.workspaceOf(it.tabId) }
        for (workspace in state.workspaces) {
            if (workspace.device != null || !workspace.savesHistory) continue
            val tabs = byWorkspace[workspace.id].orEmpty().filter { archived.add(it.archiveKey) }
            if (tabs.isEmpty()) continue
            val root = pins.folder(workspace.id, null, "archive", title)
            val today = pins.folder(workspace.id, root, day.toString(), date)
            tabs.forEach { source ->
                val customTitle = state.tabTitles[source.tabId]
                pins +=
                    PinnedItem(
                        id = UUID.randomUUID().toString(),
                        workspaceId = workspace.id,
                        parentId = today,
                        kind = PinKind.TAB,
                        title = customTitle ?: source.title.ifBlank { source.url },
                        url = source.url,
                        containerId = source.containerId,
                        staticLabel = customTitle != null,
                        createdAt = now,
                        updatedAt = now,
                        archiveKey = source.archiveKey,
                    )
            }
        }
        return state.copy(pins = pins)
    }

    private fun MutableList<PinnedItem>.folder(
        workspaceId: String,
        parentId: String?,
        key: String,
        name: String,
    ): String {
        val existing = firstOrNull {
            it.isFolder && it.workspaceId == workspaceId && it.parentId == parentId && it.archiveKey == key
        }
        if (existing != null) return existing.id
        val folder =
            PinnedItem(
                id = UUID.randomUUID().toString(),
                workspaceId = workspaceId,
                parentId = parentId,
                kind = PinKind.FOLDER,
                title = name,
                collapsed = true,
                createdAt = now,
                updatedAt = now,
                archiveKey = key,
            )
        val firstChild = indexOfFirst { it.parentId == parentId && it.workspaceId == workspaceId }
        if (parentId != null && firstChild >= 0) add(firstChild, folder) else add(folder)
        return folder.id
    }

    private val PinSource.archiveKey: String
        get() = "tab:$tabId"
}
