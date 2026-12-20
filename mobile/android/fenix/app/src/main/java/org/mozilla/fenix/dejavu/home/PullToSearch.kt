/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.ui.iconPainter

/**
 * Pulling the tabs of a workspace further down once they are scrolled to the top starts the search for a new tab, as
 * tapping the search bar does (#328). Only a swipe that starts at the top pulls: one that scrolls the tabs up to their
 * top stops there, and the next one pulls. A search mark comes down over the tabs at half the finger's speed, growing
 * as it comes, and letting go once it is whole searches; a pull back up first takes the pull back.
 *
 * @param scope Where the mark goes back up once the swipe ends.
 * @param threshold How far the mark is pulled, in pixels, before letting go searches.
 */
@Stable
internal class PullToSearch(private val scope: CoroutineScope, private val threshold: Float) {
    /** How far the mark is pulled down now, in pixels. */
    var distance by mutableFloatStateOf(0f)
        private set

    /** How far the pull went toward searching, from 0 to 1. */
    val progress: Float
        get() = if (threshold > 0f) (distance / threshold).coerceIn(0f, 1f) else 0f

    internal var enabled = true
    internal var onSearch: () -> Unit = {}
    internal var onReady: () -> Unit = {}

    // Whether the tabs scrolled during the swipe going on, which then does not pull.
    private var scrolled = false
    private var settling: Job? = null

    private fun pullTo(value: Float) {
        settling?.cancel()
        val wasReady = distance >= threshold
        distance = value.coerceIn(0f, threshold * MAX_PULL)
        if (!wasReady && distance >= threshold) onReady()
    }

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y >= 0f || distance <= 0f) return Offset.Zero
            val taken = maxOf(available.y, -distance / RESISTANCE)
            pullTo(distance + taken * RESISTANCE)
            return Offset(0f, taken)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            if (consumed.y != 0f) scrolled = true
            if (!enabled || scrolled || available.y <= 0f) return Offset.Zero
            pullTo(distance + available.y * RESISTANCE)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            scrolled = false
            val pulled = distance
            if (pulled <= 0f) return Velocity.Zero
            if (pulled >= threshold && enabled) onSearch()
            settling = scope.launch { animate(pulled, 0f) { value, _ -> distance = value } }
            // The pull ends with the swipe, without flinging the tabs.
            return available
        }
    }
}

/** A [PullToSearch] for the home screen, which runs [onSearch] while [enabled]. */
@Composable
internal fun rememberPullToSearch(enabled: Boolean, onSearch: () -> Unit): PullToSearch {
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { PULL_DISTANCE.toPx() }
    val haptics = LocalHapticFeedback.current
    val search by rememberUpdatedState(onSearch)
    val pull = remember(threshold) { PullToSearch(scope, threshold) }
    pull.enabled = enabled
    pull.onSearch = { search() }
    pull.onReady = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    return pull
}

/**
 * The search mark coming down from the top of the tabs with [pull], growing as it comes and filled in once letting go
 * searches. It shows only inside the room it is given, as if from under the bar above the tabs.
 */
@Composable
internal fun PullToSearchMark(pull: PullToSearch, modifier: Modifier = Modifier) {
    val progress = pull.progress
    if (progress <= 0f) return
    val ready = progress >= 1f
    val colors = MaterialTheme.colorScheme
    Box(modifier = modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.TopCenter) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .graphicsLayer {
                    translationY = pull.distance - MARK_SIZE.toPx()
                    alpha = progress
                    scaleX = MARK_START_SCALE + (1f - MARK_START_SCALE) * progress
                    scaleY = scaleX
                }
                .size(MARK_SIZE)
                .shadow(MARK_SHADOW, CircleShape)
                .clip(CircleShape)
                .background(if (ready) colors.primary else colors.surfaceContainerHighest),
        ) {
            Icon(
                painter = iconPainter(R.drawable.dejavu_ic_search_24),
                contentDescription = null,
                tint = if (ready) colors.onPrimary else colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

// The page moves at this share of the finger's speed, and at most this many times the distance that searches.
private const val RESISTANCE = 0.5f
private const val MAX_PULL = 1.4f
private const val MARK_START_SCALE = 0.5f
private val PULL_DISTANCE = 72.dp
internal val SEARCH_SWIPE = PULL_DISTANCE / RESISTANCE
private val MARK_SIZE = 40.dp
private val MARK_SHADOW = 4.dp
