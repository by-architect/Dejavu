/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.containers.ContainerRecord
import org.mozilla.fenix.dejavu.containers.NewTabPlaceItems
import org.mozilla.fenix.dejavu.discover.NewThing
import org.mozilla.fenix.dejavu.discover.Tip
import org.mozilla.fenix.dejavu.discover.TipGesture
import org.mozilla.fenix.dejavu.discover.newDot
import org.mozilla.fenix.dejavu.discover.rememberUnseenNewThings
import org.mozilla.fenix.dejavu.discover.tipTarget
import org.mozilla.fenix.dejavu.settings.TabSort
import org.mozilla.fenix.dejavu.ui.DejavuDropdownMenu
import org.mozilla.fenix.dejavu.ui.DejavuMenuItem
import org.mozilla.fenix.dejavu.ui.DejavuMenuLabel
import org.mozilla.fenix.dejavu.ui.iconPainter

private val ButtonSize = 48.dp
private val GroupGap = 8.dp
private const val ICON_BUTTONS = 5

internal class ClearButtonState(
    hasUnpinnedTabs: Boolean,
    hasDataToClear: Boolean,
    clearingTabs: Boolean,
    clearingData: Boolean,
    selecting: Boolean,
) {
    // The cleared tabs and data pour into the Clear button, which stays until they are in.
    val clearing = clearingTabs || clearingData
    val showClear = !selecting && (hasUnpinnedTabs || hasDataToClear || clearing)
    val clearTabs = hasUnpinnedTabs || clearingTabs
}

@Suppress("LongParameterList", "LongMethod")
@Composable
internal fun TabActionsRow(
    enabled: Boolean,
    containers: List<ContainerRecord>,
    showContainers: Boolean,
    canReopenClosedTab: Boolean,
    canOpenClipboard: Boolean,
    callbacks: WorkspacePageCallbacks,
    sort: TabSort,
    onSort: (TabSort) -> Unit,
    clear: ClearButtonState,
    motions: RowMotions,
    dataPour: DataPour?,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val count = if (clear.showClear) ICON_BUTTONS + 1 else ICON_BUTTONS
        val buttonWidth = minOf(ButtonSize, (maxWidth - GroupGap) / count)
        val button = Modifier.width(buttonWidth)
        val clearWidth = maxWidth - buttonWidth * ICON_BUTTONS - GroupGap
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        ) {
            NewTabButtonWithMenu(enabled, containers, showContainers, callbacks, button)
            SmallIconButton(
                icon = R.drawable.dejavu_ic_private_tab_24,
                description = R.string.dejavu_new_private_tab,
                enabled = enabled,
                modifier = button.newDot(NewThing.PRIVATE_TAB in rememberUnseenNewThings()),
                onClick = callbacks.onNewPrivateTabSearch,
            )
            SmallIconButton(
                icon = R.drawable.dejavu_ic_reopen_tab_24,
                description = R.string.dejavu_reopen_closed_tab,
                enabled = enabled && canReopenClosedTab,
                modifier = button.motionButton(motions, MotionButton.REOPEN),
                onClick = callbacks.onReopenClosedTab,
            )
            SmallIconButton(
                icon = R.drawable.dejavu_ic_clipboard_24,
                description = R.string.dejavu_open_clipboard_link,
                enabled = enabled && canOpenClipboard,
                modifier = button,
                onClick = callbacks.onOpenClipboard,
            )
            Spacer(Modifier.weight(1f))
            SortTabsButton(enabled, sort, onSort, button)
            if (clear.showClear) {
                val compact = clearWidth < if (clear.clearTabs) 72.dp else 108.dp
                val width = if (compact) button else Modifier.widthIn(max = clearWidth)
                ClearButton(
                    state = clear,
                    compact = compact,
                    onClear = {
                        motions.clearTapped()
                        if (clear.clearTabs) callbacks.onClearUnpinned() else callbacks.onClearData(false)
                    },
                    onClearData = {
                        motions.clearTapped()
                        callbacks.onClearData(false)
                    },
                    modifier = width.motionButton(motions, MotionButton.CLEAR).dataPourTarget(dataPour),
                )
            }
        }
    }
}

/** Hold the new tab button to choose a container or open a private tab. */
@Composable
private fun NewTabButtonWithMenu(
    enabled: Boolean,
    containers: List<ContainerRecord>,
    showContainers: Boolean,
    callbacks: WorkspacePageCallbacks,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        NewTabButton(
            description = stringResource(R.string.dejavu_new_tab),
            onClick = callbacks.onNewTabClick,
            modifier = modifier.tipTarget(Tip.NEW_TAB, TipGesture.Hold, enabled = enabled),
            enabled = enabled,
            menuOpen = menuOpen,
            onLongClick = { menuOpen = true },
        )
        DejavuDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            NewTabPlaceItems(
                containers = containers,
                showContainers = showContainers,
                onPick = { choice ->
                    menuOpen = false
                    callbacks.onNewTabInContainer(choice)
                },
                onNewPrivateTab = {
                    menuOpen = false
                    callbacks.onNewPrivateTab()
                },
                onManageContainers = {
                    menuOpen = false
                    callbacks.onManageContainers()
                },
            )
        }
    }
}

@Composable
internal fun NewTabButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    menuOpen: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(ButtonSize)
            .clip(CircleShape)
            .combinedClickable(
                enabled = enabled,
                interactionSource = interactions,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .alpha(if (enabled) 1f else 0.38f),
    ) {
        NewTabIcon(pressed || menuOpen, description)
    }
}

@Composable
private fun NewTabIcon(pressed: Boolean, description: String) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(7.dp)
    val spread = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) {
            spread.animateTo(0f, tween(90))
        } else {
            spread.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
        }
    }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(30.dp)) {
        Box(
            Modifier.size(23.dp).graphicsLayer {
                translationX = 2.5.dp.toPx() * spread.value
                translationY = -translationX
            }.border(1.5.dp, colors.primary.copy(alpha = 0.65f), shape),
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(23.dp).graphicsLayer {
                translationX = -2.5.dp.toPx() * spread.value
                translationY = -translationX
            }.background(colors.primary, shape),
        ) {
            Icon(
                painter = iconPainter(iconsR.drawable.mozac_ic_plus_24),
                contentDescription = description,
                tint = colors.onPrimary,
                modifier = Modifier.size(19.dp).graphicsLayer { rotationZ = 90f * spread.value },
            )
        }
    }
}

private val TabSort.label: Int
    get() = when (this) {
        TabSort.LAST_OPENED -> R.string.dejavu_sort_last_opened
        TabSort.LAST_USED -> R.string.dejavu_sort_last_used
        TabSort.MANUAL -> R.string.dejavu_sort_manual
    }

@Composable
private fun SortTabsButton(
    enabled: Boolean,
    sort: TabSort,
    onSort: (TabSort) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val current = stringResource(sort.label)
    Box {
        SmallIconButton(
            icon = R.drawable.mozac_ic_sort_24,
            description = R.string.dejavu_sort_tabs,
            enabled = enabled,
            modifier = modifier
                .tipTarget(Tip.SORT_TABS, TipGesture.Tap, enabled = enabled)
                .semantics { stateDescription = current },
            onClick = { menuOpen = true },
        )
        DejavuDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DejavuMenuLabel(stringResource(R.string.dejavu_sort_tabs))
            TabSort.entries.forEach { option ->
                DejavuMenuItem(
                    text = stringResource(option.label),
                    onClick = {
                        menuOpen = false
                        onSort(option)
                    },
                    trailingIcon = {
                        if (option == sort) {
                            Icon(
                                painter = iconPainter(iconsR.drawable.mozac_ic_checkmark_16),
                                contentDescription = null,
                                modifier = Modifier.semantics { selected = true },
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ClearButton(
    state: ClearButtonState,
    compact: Boolean,
    onClear: () -> Unit,
    onClearData: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clearData = stringResource(R.string.dejavu_menu_clear_data)
    val action = if (state.clearTabs) stringResource(R.string.dejavu_preferences_close_unpinned_tabs) else clearData
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .tipTarget(Tip.CLEAR, TipGesture.Hold, enabled = state.clearTabs && !state.clearing)
            .heightIn(min = ButtonSize)
            .clip(CircleShape)
            .combinedClickable(
                enabled = !state.clearing,
                role = Role.Button,
                onClickLabel = action,
                onLongClickLabel = clearData,
                onLongClick = onClearData,
                onClick = onClear,
            ),
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        if (compact) {
            Icon(
                painter = iconPainter(
                    if (state.clearTabs) R.drawable.mozac_ic_tab_group_close_24 else iconsR.drawable.mozac_ic_delete_24,
                ),
                contentDescription = action,
                tint = color,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Icon(
                painter = iconPainter(iconsR.drawable.mozac_ic_chevron_down_16),
                contentDescription = null,
                tint = color,
                modifier = Modifier.padding(start = 6.dp).size(14.dp),
            )
            Text(
                text = if (state.clearTabs) stringResource(R.string.dejavu_clear_unpinned) else clearData,
                style = MaterialTheme.typography.labelLarge,
                color = color,
                modifier = Modifier.padding(start = 4.dp, end = 10.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
