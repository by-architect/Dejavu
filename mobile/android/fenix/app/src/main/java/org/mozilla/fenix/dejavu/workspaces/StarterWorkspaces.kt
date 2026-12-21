/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.workspaces

import java.util.UUID
import org.mozilla.fenix.dejavu.sync.BuiltinContainer

/**
 * The examples a fresh install of Dejavu starts with, next to its Home workspace: a folder of pinned tabs in Home, a
 * few essentials, and the Work workspace, whose tabs open in the Work container. They are the user's to keep or change;
 * until changed they are not the user's own, see [WorkspaceState.withoutStarters], so they are never sent to Zen.
 */
internal object StarterWorkspaces {
    /**
     * A site the examples pin, with the [title] it shows until its page tells its own, and the [icon] its page names,
     * which shows before the page was opened.
     */
    class Site(val title: String, val url: String, val icon: String)

    /** The essentials, in order. */
    val Essentials = listOf(
        Site("YouTube", "https://m.youtube.com/", "https://m.youtube.com/static/favicon.ico"),
        Site("X", "https://x.com/", "https://x.com/apple-touch-icon.png"),
        Site(
            "Instagram",
            "https://www.instagram.com/",
            "https://static.cdninstagram.com/rsrc.php/yr/r/rzWiSjZRxk5.webp",
        ),
    )

    /** The pinned tabs in Home's folder: a map, a translator and the weather. */
    val Tools = listOf(
        Site("OpenStreetMap", "https://www.openstreetmap.org/", "https://www.openstreetmap.org/favicon.ico"),
        Site("Google Translate", "https://translate.google.com/", "https://www.gstatic.com/translate/favicon.ico"),
        Site("Windy", "https://www.windy.com/", "https://www.windy.com/img/favicon.png"),
    )

    /** The icon of the Work workspace: a briefcase. */
    val WorkIcon: String = String(Character.toChars(0x1F4BC))

    /**
     * [state] with the examples, around its one workspace, [home]: Home's folder [folderName] and the essentials,
     * then the Work workspace named [workName], created at [now].
     */
    fun around(
        state: WorkspaceState,
        home: Workspace,
        workName: String,
        folderName: String,
        now: Long,
    ): WorkspaceState {
        val work = Workspace(
            id = WorkspaceSerializer.newWorkspaceId(),
            name = workName,
            containerId = BuiltinContainer.WORK.guid,
            icon = WorkIcon,
            createdAt = now,
            updatedAt = now,
        )
        val folder = PinnedItem(
            id = newId(),
            workspaceId = home.id,
            parentId = null,
            kind = PinKind.FOLDER,
            title = folderName,
            createdAt = now,
            updatedAt = now,
        )
        fun pin(site: Site, parent: PinnedItem?) = PinnedItem(
            id = newId(),
            workspaceId = parent?.workspaceId,
            parentId = parent?.id,
            kind = PinKind.TAB,
            title = site.title,
            url = site.url,
            essential = parent == null,
            createdAt = now,
            updatedAt = now,
        )
        val pins = listOf(folder) + Tools.map { pin(it, folder) } + Essentials.map { pin(it, null) }
        return state.copy(
            workspaces = state.workspaces + work,
            pins = state.pins + pins,
            starters = state.starters + work.id + pins.map { it.id },
        )
    }

    /**
     * The wallpapers the workspaces of a fresh install start with, by workspace id: a blurred white, or a blurred black
     * when the app starts [dark], which suit everyone, for Home and Work while they still have the colors they started
     * with.
     */
    fun firstWallpapers(state: WorkspaceState, dark: Boolean): Map<String, WallpaperArt> {
        val art = if (dark) WallpaperArt.BLACK else WallpaperArt.WHITE
        val home = state.workspaces.firstOrNull()?.takeIf { it.theme == null }
        val works = state.workspaces.filter { it.id in state.starters && it.theme == null }
        return (listOfNotNull(home) + works).associate { it.id to art }
    }

    private fun newId() = UUID.randomUUID().toString()
}

/**
 * This state without the examples of a fresh install, [WorkspaceState.starters], that are still as they came: what is
 * the user's own. A folder goes only with everything in it, and what is in a folder that stays, stays with it. The
 * Work workspace stays while it has open tabs or pinned tabs.
 */
internal fun WorkspaceState.withoutStarters(): WorkspaceState {
    if (starters.isEmpty()) return this
    val keptPins = withoutStarterPins().pins
    val droppedWorkspaces = workspaces.filter { workspace ->
        workspace.id in starters && workspace.updatedAt == workspace.createdAt &&
            keptPins.none { it.workspaceId == workspace.id } && workspace.id !in assignments.values
    }.map { it.id }.toSet()
    val kept = workspaces.filterNot { it.id in droppedWorkspaces }.ifEmpty { return this }
    return copy(
        workspaces = kept,
        pins = keptPins,
        activeWorkspaceId = activeWorkspaceId.takeIf { id -> kept.any { it.id == id } } ?: kept.first().id,
        starters = emptySet(),
    )
}

/** Importing tabs replaces just the untouched example pins and essentials, leaving Work for sync to handle. */
internal fun WorkspaceState.withoutStarterPins(): WorkspaceState {
    if (starters.isEmpty()) return this
    val untouched = pins.filter { it.id in starters && it.updatedAt == it.createdAt }.map { it.id }.toSet()
    val folders = pins.filter { it.isFolder && it.id in untouched && descendantIds(it.id).all(untouched::contains) }
        .map { it.id }.toSet()
    val keptPins = pins.filterNot { item ->
        val gone = if (item.isFolder) item.id in folders else item.parentId == null || item.parentId in folders
        item.id in untouched && gone
    }
    return copy(pins = keptPins, starters = starters.intersect(workspaces.map { it.id }))
}
