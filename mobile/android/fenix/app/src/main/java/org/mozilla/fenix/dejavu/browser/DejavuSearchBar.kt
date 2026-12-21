/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import mozilla.components.browser.state.search.SearchEngine
import org.mozilla.fenix.components.components
import org.mozilla.fenix.dejavu.ui.DejavuMotion

/**
 * The floating address bar with container and engine choices and a rounded card of suggestions below.
 * A tap beside them ends the search. "@" and some letters of an engine's name
 * list the engines that match in place of the suggestions, to pick with the keyboard: the arrows or Tab move through
 * them, Enter or a space picks one, which empties the field for the search.
 *
 * @param query What the address bar holds.
 * @param onQueryChange Replaces what the address bar holds.
 * @param onDismiss Ends the search, for a tap beside the pill and the suggestions.
 * @param chips Where the search opens and which engine it searches with.
 * @param toolbar The address bar, drawn see-through so the pill shows around its field.
 * @param suggestions The search suggestions.
 */
@Suppress("LongMethod", "LongParameterList")
@Composable
fun DejavuFloatingSearch(
    query: String,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    chips: @Composable () -> Unit,
    toolbar: @Composable () -> Unit,
    suggestions: @Composable (Modifier) -> Unit,
) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(FLOAT_IN_MS, easing = FastOutSlowInEasing)) }
    val colors = MaterialTheme.colorScheme
    val seeThrough = isSearchScreenSeeThrough
    val cardColor = colors.surfaceContainerHigh.copy(alpha = if (seeThrough) FLOATING_CARD_ALPHA else 1f)
    val stripColor = colors.surfaceContainer.copy(alpha = if (seeThrough) FLOATING_CARD_ALPHA else 1f)

    val appStore = components.appStore
    val engines = rememberAtEngines()
    val matches = remember(query, engines) { enginesMatching(query, engines) }
    var highlighted by remember(matches) { mutableIntStateOf(0) }
    fun pick(engine: SearchEngine) {
        selectSearchEngine(appStore, engine)
        onQueryChange("")
    }
    // A space after "@name" picks the best match, as Enter does.
    LaunchedEffect(query, engines) {
        if (query.startsWith('@') && query.endsWith(' ') && query.count { it == ' ' } == 1) {
            enginesMatching(query.trimEnd(), engines)?.firstOrNull()?.let { pick(it.engine) }
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) },
    ) {
        val topRoom = if (maxHeight < FLOATING_TIGHT_HEIGHT) {
            FLOATING_MIN_TOP
        } else {
            (maxHeight * FLOATING_TOP_FRACTION).coerceIn(FLOATING_MIN_TOP, FLOATING_MAX_TOP)
        }
        Layout(
            measurePolicy = FloatingSearchLayout,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = FLOATING_MAX_WIDTH)
                .fillMaxWidth()
                .padding(start = FLOATING_SIDE_ROOM, end = FLOATING_SIDE_ROOM, top = topRoom, bottom = FLOATING_GAP)
                .graphicsLayer {
                    alpha = shown.value
                    val scale = FLOATING_START_SCALE + (1f - FLOATING_START_SCALE) * shown.value
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
                // Seen before the address bar's field, so the keys move through the engines instead of its text.
                .onPreviewKeyEvent { event ->
                    val listed = matches ?: return@onPreviewKeyEvent false
                    handleEngineKey(
                        event = event,
                        count = listed.size,
                        highlighted = highlighted.coerceAtMost(listed.lastIndex),
                        onHighlight = { highlighted = it },
                        onPick = { pick(listed[highlighted.coerceAtMost(listed.lastIndex)].engine) },
                    )
                },
            content = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(FLOATING_CARD_RADIUS))
                        .background(stripColor),
                ) {
                    chips()
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(FLOATING_ELEVATION, CircleShape)
                        .clip(CircleShape)
                        .background(cardColor),
                ) {
                    toolbar()
                }
                // "@" and letters that match no engine have nothing to suggest, so no empty card shows below the pill.
                val noEngine = matches == null && query.startsWith('@') && !query.contains(' ')
                if (noEngine) return@Layout
                Column(
                    modifier = Modifier
                        .heightIn(max = FLOATING_MAX_SUGGESTIONS_HEIGHT)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(FLOATING_CARD_RADIUS))
                        .background(cardColor),
                ) {
                    if (matches != null) {
                        EngineList(
                            matches = matches,
                            highlighted = highlighted.coerceAtMost(matches.lastIndex),
                            onPick = ::pick,
                            modifier = Modifier.fillMaxWidth().padding(bottom = FLOATING_GAP),
                        )
                    } else {
                        suggestions(Modifier.weight(1f, fill = false))
                    }
                }
            },
        )
    }
}

private const val FLOAT_IN_MS = 180
private const val FLOATING_START_SCALE = 0.96f
private const val FLOATING_CARD_ALPHA = 0.92f
private const val FLOATING_TOP_FRACTION = 0.18f
private val FLOATING_MIN_TOP = 16.dp
private val FLOATING_MAX_TOP = 160.dp
private val FLOATING_TIGHT_HEIGHT = 560.dp
private val FLOATING_MAX_WIDTH = 720.dp
private val FLOATING_SIDE_ROOM = 24.dp
private val FLOATING_GAP = 8.dp
private val FLOATING_ELEVATION = 12.dp
private val FLOATING_CARD_RADIUS = 24.dp
private val FLOATING_MAX_SUGGESTIONS_HEIGHT = 480.dp
private val FLOATING_MIN_STACK_HEIGHT = 232.dp
private val FLOATING_MIN_ROW_WIDTH = 480.dp
private const val FLOATING_CHIPS_FRACTION = 0.4f

// Keep the field focused as the keyboard opens, moving the chips beside it on short, wide screens.
private val FloatingSearchLayout = MeasurePolicy { items, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val gap = FLOATING_GAP.roundToPx()
    val beside = height < FLOATING_MIN_STACK_HEIGHT.roundToPx() && width >= FLOATING_MIN_ROW_WIDTH.roundToPx()
    val chipsWidth = if (beside) (width * FLOATING_CHIPS_FRACTION).toInt() else width
    val start = if (beside) chipsWidth + gap else 0
    val fieldWidth = width - start
    val field = items[1].measure(Constraints(maxWidth = fieldWidth, maxHeight = height))
    val chipsHeight = if (beside) height else (height - field.height - gap).coerceAtLeast(0)
    val choices = items[0].measure(Constraints(maxWidth = chipsWidth, maxHeight = chipsHeight))
    val top = if (beside || choices.height == 0) 0 else choices.height + gap
    val below = top + field.height + gap
    val results = items.getOrNull(2)?.measure(
        Constraints(maxWidth = fieldWidth, maxHeight = (height - below).coerceAtLeast(0)),
    )
    layout(width, height) {
        choices.placeRelative(0, 0)
        field.placeRelative(start, top)
        results?.placeRelative(start, below)
    }
}

private const val STEADY_FRAMES = 3
private const val STEADY_FRAME_NANOS = 34_000_000L
private const val MAX_SETTLE_NANOS = 500_000_000L

/**
 * Waits until the screen is drawn at a steady pace again, for at most [maxNanos], so that an animation started next is
 * not skipped through while a screen that just opened is still setting itself up. With animations off, nothing waits.
 */
internal suspend fun awaitSteadyFrames(maxNanos: Long = MAX_SETTLE_NANOS) {
    if (!DejavuMotion.animates) return
    val first = withFrameNanos { it }
    var last = first
    var steady = 0
    while (steady < STEADY_FRAMES && last - first < maxNanos) {
        val now = withFrameNanos { it }
        steady = if (now - last <= STEADY_FRAME_NANOS) steady + 1 else 0
        last = now
    }
}

/**
 * A search started with New tab over a shown page. It opens over the page, as tapping the address bar does, and what
 * is searched or typed opens in a new tab instead of in that page's tab.
 */
object NewTabSearch {
    @Volatile
    private var tabId: String? = null

    /** Starts a search over the tab with [tabId] that opens in a new tab. */
    fun start(tabId: String) {
        this.tabId = tabId
    }

    /** Lets the next search started from a page open in that page, as usual. */
    fun clear() {
        tabId = null
    }

    /** Whether the search started from the tab with [sourceTabId] opens in a new tab rather than in that tab. */
    fun isFor(sourceTabId: String?): Boolean = sourceTabId != null && sourceTabId == tabId
}
