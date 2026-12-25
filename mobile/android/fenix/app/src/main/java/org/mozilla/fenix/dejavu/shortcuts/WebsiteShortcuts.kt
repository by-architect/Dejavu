/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.shortcuts

import android.content.Intent
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.feature.customtabs.SHORTCUT_CATEGORY
import mozilla.components.feature.customtabs.isCustomTabIntent
import mozilla.components.support.utils.toSafeIntent
import org.mozilla.fenix.dejavu.ExternalLinkChoice
import org.mozilla.fenix.dejavu.containers.ContainerPick
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState

/**
 * Website shortcuts on the phone's home screen (#338) open in the workspace and the container of the tab they were made
 * from, while both are still there, and never ask where they open, as the user made them in Dejavu.
 */
internal object WebsiteShortcuts {
    private const val EXTRA_WORKSPACE = "org.mozilla.fenix.dejavu.extra.SHORTCUT_WORKSPACE"
    private const val EXTRA_CONTAINER = "org.mozilla.fenix.dejavu.extra.SHORTCUT_CONTAINER"

    /**
     * [intent], the intent of a shortcut made from [tab], with the workspace the tab is in, as [workspaces] have it,
     * and its container, temporary ones included, as [isTemporary] tells.
     */
    fun withPlaceOf(
        intent: Intent,
        tab: TabSessionState,
        workspaces: WorkspaceState?,
        isTemporary: (String) -> Boolean,
    ): Intent = intent.apply {
        workspaces?.let { putExtra(EXTRA_WORKSPACE, it.workspaceOf(tab.id)) }
        putExtra(EXTRA_CONTAINER, placeOf(tab.contextId, isTemporary).key)
    }

    /** Whether [intent] opens a website shortcut of the home screen rather than a link from another app. */
    fun isShortcut(intent: Intent): Boolean {
        val safe = intent.toSafeIntent()
        return safe.action == Intent.ACTION_VIEW && safe.categories?.contains(SHORTCUT_CATEGORY) == true &&
            !isCustomTabIntent(safe)
    }

    /**
     * Lets the website shortcut [intent] open where its tab was, see [ExternalLinkChoice]: in its workspace, while
     * [workspaces] still have it, and in its container, which a tab only joins while the browser has it. Shortcuts made
     * before Dejavu remembered where they were made open like links from other apps.
     */
    fun openWhereMade(intent: Intent, workspaces: WorkspaceState) {
        val safe = intent.toSafeIntent()
        val workspaceId = safe.getStringExtra(EXTRA_WORKSPACE)
            ?.takeIf { id -> workspaces.workspaces.any { it.id == id } }
            ?: return
        ExternalLinkChoice.set(workspaceId, ContainerPick.fromKey(safe.getStringExtra(EXTRA_CONTAINER)))
    }

    /** Where a tab in the container [contextId] is, as a shortcut keeps it. */
    internal fun placeOf(contextId: String?, isTemporary: (String) -> Boolean): ContainerPick = when {
        contextId == null -> ContainerPick.NoContainer
        isTemporary(contextId) -> ContainerPick.Temporary
        else -> ContainerPick.Container(contextId)
    }
}
