/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.containers

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.ui.DejavuDropdownMenu
import org.mozilla.fenix.dejavu.ui.DejavuMenuDivider
import org.mozilla.fenix.dejavu.ui.DejavuMenuItem
import org.mozilla.fenix.dejavu.ui.DejavuMenuLabel
import org.mozilla.fenix.dejavu.ui.iconPainter

/**
 * The items of a [DejavuDropdownMenu] that a held new tab button opens: no container, a private tab, the containers
 * with a shortcut to the container settings, and a new temporary container, then the open temporary ones. Without
 * [showContainers] only the private tab shows, as in the workspace of a device on the account, which would not keep
 * containers.
 *
 * @param containers The containers to offer, permanent and temporary.
 * @param showContainers Whether the containers show at all.
 * @param onPick Opens the new tab in the picked container, or outside of any.
 * @param onNewPrivateTab Opens a new private tab.
 * @param onManageContainers Opens the container settings.
 */
@Composable
internal fun NewTabPlaceItems(
    containers: List<ContainerRecord>,
    showContainers: Boolean,
    onPick: (ContainerPick) -> Unit,
    onNewPrivateTab: () -> Unit,
    onManageContainers: () -> Unit,
) {
    val (permanent, temporary) = containers.filter { showContainers }.splitTemporary()
    if (showContainers) {
        DejavuMenuLabel(stringResource(R.string.dejavu_new_tab_in_container))
        DejavuMenuItem(
            text = stringResource(R.string.dejavu_new_tab_no_container),
            leadingIcon = { NoContainerIcon() },
            onClick = { onPick(ContainerPick.NoContainer) },
        )
    }
    DejavuMenuItem(
        text = stringResource(R.string.dejavu_new_private_tab),
        leadingIcon = {
            Icon(
                painter = iconPainter(R.drawable.dejavu_ic_private_tab_24),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        },
        onClick = onNewPrivateTab,
    )
    if (!showContainers) return
    DejavuMenuDivider()
    permanent.forEach { container ->
        DejavuMenuItem(
            text = container.name,
            leadingIcon = { ContainerIcon(container) },
            onClick = { onPick(ContainerPick.Container(container.contextId)) },
        )
    }
    DejavuMenuItem(
        text = stringResource(R.string.dejavu_container_add),
        leadingIcon = {
            Icon(
                painter = iconPainter(iconsR.drawable.mozac_ic_plus_24),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        },
        onClick = onManageContainers,
    )
    DejavuMenuDivider()
    DejavuMenuItem(
        text = stringResource(R.string.dejavu_new_tab_temporary_container),
        leadingIcon = { TemporaryContainerIcon() },
        onClick = { onPick(ContainerPick.Temporary) },
    )
    if (temporary.isNotEmpty()) DejavuMenuLabel(stringResource(R.string.dejavu_open_temporary_containers))
    temporary.forEach { container ->
        DejavuMenuItem(
            text = container.name,
            leadingIcon = { ContainerIcon(container) },
            onClick = { onPick(ContainerPick.Container(container.contextId)) },
        )
    }
}
