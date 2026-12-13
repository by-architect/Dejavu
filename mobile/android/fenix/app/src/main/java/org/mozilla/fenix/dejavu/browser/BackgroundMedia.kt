/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import java.util.concurrent.ConcurrentHashMap
import mozilla.components.browser.engine.gecko.GeckoEngineSession
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.MediaSessionAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.mediasession.MediaSession
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store

/**
 * Keeps playing what a tab plays while its page is not shown (#119): behind the home screen, in another tab or with
 * Dejavu in the background, where Firefox's media notification shows it, see
 * [org.mozilla.fenix.media.MediaSessionService]. A hidden page is told it is hidden, and many pages, like YouTube, then
 * pause, so the page of the media the home screen's player shows stays active while hidden, see
 * [GeckoEngineSession.keepActiveWhileHidden]: the one that plays, or else the one paused last. Only that one, so
 * pages that merely have paused media do not all stay active.
 */
internal class BackgroundMediaMiddleware(
    private val isAppInForeground: () -> Boolean = {
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    },
    private val runOnMain: (() -> Unit) -> Unit = { Handler(Looper.getMainLooper()).post(it) },
    private val keepActive: (EngineSession, Boolean, Boolean) -> Unit = { session, keep, inForeground ->
        (session as? GeckoEngineSession)?.keepActiveWhileHidden(keep, inForeground)
    },
) : Middleware<BrowserState, BrowserAction> {
    // The session kept active, and the tab it belongs to.
    private var kept: EngineSession? = null

    override fun invoke(
        store: Store<BrowserState, BrowserAction>,
        next: (BrowserAction) -> Unit,
        action: BrowserAction,
    ) {
        next(action)
        MediaClock.record(action, store.state)
        if (action is MediaSessionAction || action is TabListAction || action is EngineAction) update(store.state)
    }

    private fun update(state: BrowserState) {
        val session = state.playingTabSession()
        val old = kept
        if (session === old) return
        kept = session
        if (old != null) runOnMain { runCatching { keepActive(old, false, isAppInForeground()) } }
        if (session != null) runOnMain { runCatching { keepActive(session, true, isAppInForeground()) } }
    }

    /** The engine session of the tab that plays, or else of the one paused last, among the tabs that are awake. */
    private fun BrowserState.playingTabSession(): EngineSession? = tabs
        .mapNotNull { tab ->
            val session = tab.engineState.engineSession ?: return@mapNotNull null
            tab.mediaSessionState?.takeIf { it.playbackState in KeptStates }?.let { session to it }
        }
        .maxByOrNull { it.second }
        ?.first

    private companion object {
        val KeptStates = setOf(MediaSession.PlaybackState.PLAYING, MediaSession.PlaybackState.PAUSED)
    }
}

/**
 * Where the media of each tab is. Pages tell where their media is only now and then, like when it starts, pauses or
 * seeks, and Firefox keeps no time with it, so this notes when each was told: from there, media that plays moves on at
 * its speed. The player on the home screen reads it, see [org.mozilla.fenix.dejavu.home.MediaPlayerBar].
 */
internal object MediaClock {
    private class Mark(val position: Double, val at: Long, val rate: Double, val playing: Boolean)

    private val marks = ConcurrentHashMap<String, Mark>()

    /** Where the media of the tab [tabId] is now, in seconds, or `null` when its page never told. */
    fun positionOf(tabId: String, now: Long = SystemClock.elapsedRealtime()): Double? =
        marks[tabId]?.let { it.positionAt(now) }

    /** Takes note of what [action] tells of where media is, with [state] the browser's state after it. */
    fun record(action: BrowserAction, state: BrowserState, now: Long = SystemClock.elapsedRealtime()) {
        when (action) {
            is MediaSessionAction.UpdateMediaPositionStateAction -> {
                val playing = state.findTab(action.tabId)?.mediaSessionState?.playbackState ==
                    MediaSession.PlaybackState.PLAYING
                // A rate of 0 is what pages that never told one send; they play at normal speed.
                val rate = action.positionState.playbackRate.takeIf { it > 0 } ?: 1.0
                marks[action.tabId] = Mark(action.positionState.position, now, rate, playing)
            }
            is MediaSessionAction.UpdateMediaPlaybackStateAction -> marks[action.tabId]?.let { mark ->
                val playing = action.playbackState == MediaSession.PlaybackState.PLAYING
                if (playing != mark.playing) marks[action.tabId] = Mark(mark.positionAt(now), now, mark.rate, playing)
            }
            is MediaSessionAction.DeactivatedMediaSessionAction -> marks.remove(action.tabId)
            is TabListAction.RemoveTabAction -> marks.remove(action.tabId)
            else -> Unit
        }
    }

    private fun Mark.positionAt(now: Long): Double =
        if (playing) position + (now - at) / MILLIS_PER_SECOND * rate else position

    private const val MILLIS_PER_SECOND = 1000.0
}
