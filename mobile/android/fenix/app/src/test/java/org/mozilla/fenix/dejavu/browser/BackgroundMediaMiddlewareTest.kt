/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import io.mockk.mockk
import mozilla.components.browser.state.action.MediaSessionAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.MediaSessionState
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.mediasession.MediaSession
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackgroundMediaMiddlewareTest {
    private val music: EngineSession = mockk(relaxed = true)
    private val video: EngineSession = mockk(relaxed = true)
    private val calls = mutableListOf<Pair<EngineSession, Boolean>>()

    private fun media(state: MediaSession.PlaybackState, timestamp: Long) =
        MediaSessionState(controller = mockk(relaxed = true), playbackState = state, timestamp = timestamp)

    private val store = BrowserStore(
        initialState = BrowserState(
            tabs = listOf(
                createTab("https://music.example/", id = "music", engineSession = music)
                    .copy(mediaSessionState = media(MediaSession.PlaybackState.PLAYING, timestamp = 1)),
                createTab("https://video.example/", id = "video", engineSession = video)
                    .copy(mediaSessionState = media(MediaSession.PlaybackState.PAUSED, timestamp = 2)),
                createTab("https://plain.example/", id = "plain"),
            ),
            selectedTabId = "plain",
        ),
        middleware = listOf(
            BackgroundMediaMiddleware(
                isAppInForeground = { false },
                runOnMain = { it() },
                keepActive = { session, keep, _ -> calls += session to keep },
            ),
        ),
    )

    @Test
    fun `the page that plays stays active while hidden, and only it`() {
        store.dispatch(TabListAction.SelectTabAction("plain"))
        assertEquals(listOf(music to true), calls)

        // It plays on: nothing changes.
        store.dispatch(TabListAction.SelectTabAction("music"))
        assertEquals(listOf(music to true), calls)
    }

    @Test
    fun `once it stops, the page paused last takes its place, and none once that one closes`() {
        store.dispatch(TabListAction.SelectTabAction("plain"))
        calls.clear()

        store.dispatch(MediaSessionAction.UpdateMediaPlaybackStateAction("music", MediaSession.PlaybackState.STOPPED))
        assertEquals(listOf(music to false, video to true), calls)
        calls.clear()

        store.dispatch(TabListAction.RemoveTabAction("video"))
        assertEquals(listOf(video to false), calls)
    }

    @Test
    fun `the media clock moves on while the media plays, from where the page last said`() {
        val tab = "clock"
        val state = BrowserState(
            tabs = listOf(
                createTab("https://clock.example/", id = tab)
                    .copy(mediaSessionState = media(MediaSession.PlaybackState.PLAYING, timestamp = 1)),
            ),
        )
        MediaClock.record(
            MediaSessionAction.UpdateMediaPositionStateAction(tab, MediaSession.PositionState(240.0, 30.0, 1.0)),
            state,
            now = 1_000,
        )
        assertEquals(40.0, MediaClock.positionOf(tab, now = 11_000)!!, 0.001)

        MediaClock.record(MediaSessionAction.UpdateMediaPlaybackStateAction(tab, MediaSession.PlaybackState.PAUSED), state, now = 11_000)
        assertEquals(40.0, MediaClock.positionOf(tab, now = 60_000)!!, 0.001)

        MediaClock.record(MediaSessionAction.UpdateMediaPlaybackStateAction(tab, MediaSession.PlaybackState.PLAYING), state, now = 60_000)
        assertEquals(45.0, MediaClock.positionOf(tab, now = 65_000)!!, 0.001)

        MediaClock.record(TabListAction.RemoveTabAction(tab), state, now = 65_000)
        assertEquals(null, MediaClock.positionOf(tab, now = 70_000))
    }
}
