/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.browser.closeOnMiddleClick
import org.mozilla.fenix.dejavu.browser.tabZoomTarget
import org.mozilla.fenix.dejavu.containers.ContainerRecord
import org.mozilla.fenix.dejavu.containers.color
import org.mozilla.fenix.dejavu.discover.Tip
import org.mozilla.fenix.dejavu.discover.TipGesture
import org.mozilla.fenix.dejavu.discover.tipTarget
import org.mozilla.fenix.dejavu.ui.iconPainter
import org.mozilla.fenix.dejavu.workspaces.PinnedItem
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository

private val TileHeight = 52.dp
private val TileGap = 8.dp
private val MinTileWidth = 64.dp
private val TileShape = RoundedCornerShape(14.dp)
private const val MIN_COLUMNS = 3
private const val DIMMED_ALPHA = 0.55f
private const val LIGHT_DIMMED_ALPHA = 0.7f
private const val CLOSED_TILE_ALPHA = 0.5f

/**
 * An essential being reordered.
 *
 * @property pinId The long-pressed essential.
 * @property start Where the long press happened, relative to the grid.
 * @property pointer Finger position, relative to the grid.
 * @property moved Whether the finger moved enough to be a drag rather than a long press.
 * @property index Position the essential would be dropped at.
 */
private data class EssentialDrag(
    val pinId: String,
    val start: Offset,
    val pointer: Offset,
    val moved: Boolean,
    val index: Int,
)

/**
 * The essentials every workspace shares, as a grid of icons like in Zen. They take as few rows as fit, holding as many
 * essentials each as can be, see [essentialRows], and the tiles of a row share its whole width, so the grid never has
 * gaps. Long-pressing one selects it; keeping the finger down and moving reorders it.
 *
 * @param isDropTarget Whether tabs dragged on the workspace page would be dropped here.
 */
@Suppress("LongParameterList", "LongMethod")
@Composable
internal fun EssentialsGrid(
    essentials: List<PinnedItem>,
    showNames: Boolean,
    tabsById: Map<String, TabSessionState>,
    selectedTabId: String?,
    containers: Map<String, ContainerRecord>,
    selection: Selection?,
    isDropTarget: Boolean,
    onClick: (PinnedItem) -> Unit,
    onStartDrag: (PinnedItem) -> Unit,
    onMove: (pinId: String, index: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var drag by remember { mutableStateOf<EssentialDrag?>(null) }
    val latestEssentials by rememberUpdatedState(essentials)
    val latestOnStartDrag by rememberUpdatedState(onStartDrag)
    val latestOnMove by rememberUpdatedState(onMove)
    val haptics = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val density = LocalDensity.current
    val shape = RoundedCornerShape(18.dp)
    val nameHeight = MaterialTheme.typography.labelMedium.lineHeight
    val tileHeight = if (showNames) TileHeight + with(density) { nameHeight.toDp() } else TileHeight

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(shape)
            .border(2.dp, if (isDropTarget) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
            .padding(4.dp),
    ) {
        val columns = ((maxWidth + TileGap) / (MinTileWidth + TileGap)).toInt().coerceAtLeast(MIN_COLUMNS)
        val gridWidth = with(density) { maxWidth.toPx() }
        val gapPx = with(density) { TileGap.toPx() }
        val cellHeight = with(density) { (tileHeight + TileGap).toPx() }

        // The first essential of the row at [position] and how many essentials the row holds.
        fun rowAt(position: Offset): Pair<Int, Int>? {
            val sizes = essentialRows(latestEssentials.size, columns)
            val row = (position.y / cellHeight).toInt().coerceAtLeast(0)
            val size = sizes.getOrNull(row) ?: return null
            return sizes.take(row).sum() to size
        }

        // How far apart the tiles of a row of [size] essentials are, a tile and a gap.
        fun cellWidth(size: Int) = (gridWidth + gapPx) / size

        // The essential under [position], or `null` between the tiles.
        fun tileAt(position: Offset): Int? {
            val (start, size) = rowAt(position) ?: return null
            val cell = cellWidth(size)
            val column = (position.x / cell).toInt()
            val onTile = column in 0 until size && position.x - column * cell < cell - gapPx
            return if (onTile) start + column else null
        }

        // The place an essential dropped at [position] takes: the one of the nearest tile.
        fun indexAt(position: Offset): Int {
            val last = (latestEssentials.size - 1).coerceAtLeast(0)
            val (start, size) = rowAt(position) ?: return last
            val column = ((position.x + gapPx / 2) / cellWidth(size)).toInt().coerceIn(0, size - 1)
            return (start + column).coerceIn(0, last)
        }

        val current = drag
        val ordered = if (current != null && current.moved) {
            val dragged = essentials.firstOrNull { it.id == current.pinId }
            if (dragged == null) {
                essentials
            } else {
                (essentials - dragged).toMutableList().apply { add(current.index.coerceIn(0, size), dragged) }
            }
        } else {
            essentials
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(TileGap),
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(columns, gridWidth, cellHeight) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { offset ->
                            val index = tileAt(offset) ?: -1
                            val item = latestEssentials.getOrNull(index)
                            if (item != null) {
                                drag = EssentialDrag(item.id, offset, offset, moved = false, index = index)
                                latestOnStartDrag(item)
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        },
                        onDrag = { change, amount ->
                            val dragging = drag ?: return@detectDragGesturesAfterLongPress
                            change.consume()
                            val pointer = dragging.pointer + amount
                            val moved = dragging.moved || (pointer - dragging.start).getDistance() > touchSlop
                            drag = dragging.copy(
                                pointer = pointer,
                                moved = moved,
                                index = if (moved) indexAt(pointer) else dragging.index,
                            )
                        },
                        onDragEnd = {
                            val dragging = drag
                            drag = null
                            if (dragging != null && dragging.moved) latestOnMove(dragging.pinId, dragging.index)
                        },
                        onDragCancel = { drag = null },
                    )
                },
        ) {
            ordered.inRows(essentialRows(ordered.size, columns)).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(TileGap), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { item ->
                        val tab = item.tabId?.let { tabsById[it] }
                        EssentialTile(
                            item = item,
                            showName = showNames,
                            tab = tab,
                            container = (tab?.contextId ?: item.containerId)?.let { containers[it] },
                            isCurrent = tab != null && tab.id == selectedTabId,
                            selection = selection?.let { item.id in it.pinIds },
                            isDragged = current?.moved == true && current.pinId == item.id,
                            onClick = { if (drag == null) onClick(item) },
                            modifier = Modifier
                                .weight(1f)
                                .height(tileHeight)
                                .tabZoomTarget(tab?.id)
                                // Essentials stay, so a middle-click does nothing, and does not open one either.
                                .closeOnMiddleClick(null)
                                .tipTarget(
                                    Tip.ESSENTIAL_HOLD,
                                    TipGesture.Hold,
                                    enabled = selection == null && item.id == essentials.firstOrNull()?.id,
                                ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * How many of [count] essentials each row of the grid holds, when a row has room for [columns]: as few rows as that
 * allows, as evenly filled as can be, the fuller rows first. Six essentials in rows of four make two rows of three.
 */
internal fun essentialRows(count: Int, columns: Int): List<Int> {
    if (count <= 0 || columns <= 0) return emptyList()
    val rows = (count + columns - 1) / columns
    return List(rows) { row -> count / rows + if (row < count % rows) 1 else 0 }
}

/**
 * The ones of [essentials] the home screen shows on this phone (issue #278): none while [shown] is off, else all but
 * the [hidden] ones, by id.
 */
internal fun shownEssentials(essentials: List<PinnedItem>, shown: Boolean, hidden: Set<String>): List<PinnedItem> =
    if (shown) essentials.filterNot { it.id in hidden } else emptyList()

/**
 * Where essential [pinId] goes among all the essentials of its [group], by id and in order, hidden ones too, once
 * dropped at [index] among the [shown] ones: in front of the shown essential it was dropped in front of, or right after
 * the last shown one. The place counts the essentials without [pinId], as [WorkspaceRepository.moveEssential] does.
 */
internal fun groupIndexOfShown(group: List<String>, shown: List<String>, pinId: String, index: Int): Int {
    val others = group - pinId
    val shownOthers = shown - pinId
    return when {
        shownOthers.isEmpty() -> group.indexOf(pinId).coerceIn(0, others.size)
        index < shownOthers.size -> others.indexOf(shownOthers[index.coerceAtLeast(0)])
        else -> others.indexOf(shownOthers.last()) + 1
    }
}

/** This list cut into rows of [sizes] items, in order. */
internal fun <T> List<T>.inRows(sizes: List<Int>): List<List<T>> {
    var start = 0
    return sizes.map { size -> subList(start, start + size).also { start += size } }
}

@Suppress("LongParameterList")
@Composable
private fun EssentialTile(
    item: PinnedItem,
    showName: Boolean,
    tab: TabSessionState?,
    container: ContainerRecord?,
    isCurrent: Boolean,
    selection: Boolean?,
    isDragged: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = item.label(tab)
    val isAwake = tab?.isAwake == true
    val status = stringResource(
        when {
            isAwake -> R.string.dejavu_essential_awake
            tab != null -> R.string.dejavu_essential_sleeping
            else -> R.string.dejavu_essential_closed
        },
    )
    val colors = MaterialTheme.colorScheme
    val light = colors.surface.luminance() > colors.onSurface.luminance()
    val highlighted = isDragged || (isCurrent && selection == null)
    val background = when {
        selection == true -> colors.secondaryContainer
        highlighted -> colors.primaryContainer
        isAwake -> if (light) colors.surfaceContainerLowest else colors.surfaceContainerHighest
        light -> colors.surfaceContainerHigh
        else -> colors.surfaceContainerHigh.copy(alpha = CLOSED_TILE_ALPHA)
    }
    val outline = when {
        highlighted || isAwake -> colors.primary
        light -> colors.outline
        else -> Color.Transparent
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(TileShape)
            .background(background)
            .border(if (highlighted) 2.dp else 1.dp, outline, TileShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = title
                stateDescription = status
                selected = selection ?: isCurrent
            },
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            val iconAlpha = when {
                isAwake -> 1f
                light -> LIGHT_DIMMED_ALPHA
                else -> DIMMED_ALPHA
            }
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(30.dp).alpha(iconAlpha)) {
                SiteIcon(url = tab?.content?.url ?: item.pageUrl, size = 22.dp)
            }
            if (showName) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selection == true) colors.onSecondaryContainer else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
        if (isAwake) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .size(7.dp)
                    .background(colors.primary, CircleShape),
            )
        }
        if (container != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
                    .width(16.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(container.color.color),
            )
        }
        if (selection == true) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            ) {
                Icon(
                    painter = iconPainter(iconsR.drawable.mozac_ic_checkmark_16),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}
