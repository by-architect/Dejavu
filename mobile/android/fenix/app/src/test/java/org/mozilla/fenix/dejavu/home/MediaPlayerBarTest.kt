/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import io.mockk.mockk
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.MediaSessionState
import mozilla.components.browser.state.state.createTab
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.mediasession.MediaSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MediaPlayerBarTest {
    private fun media(state: MediaSession.PlaybackState, timestamp: Long) =
        MediaSessionState(controller = mockk(relaxed = true), playbackState = state, timestamp = timestamp)

    @Test
    fun `media playing on past its end started over, and the time runs on from the start`() {
        assertEquals(12.0, shownPosition(12.0, duration = 20.0), 0.001)
        assertEquals(20.0, shownPosition(20.3, duration = 20.0), 0.001)
        assertEquals(3.0, shownPosition(23.0, duration = 20.0), 0.001)
        assertEquals(5.0, shownPosition(65.0, duration = 20.0), 0.001)
        assertEquals(0.0, shownPosition(-2.0, duration = 20.0), 0.001)
    }

    @Test
    fun `times show as the clock does`() {
        assertEquals("0:00", formatMediaTime(0.0))
        assertEquals("0:07", formatMediaTime(7.9))
        assertEquals("3:05", formatMediaTime(185.0))
        assertEquals("59:59", formatMediaTime(3599.0))
        assertEquals("1:02:09", formatMediaTime(3729.0))
        assertEquals("0:00", formatMediaTime(-3.0))
    }

    @Test
    fun `the player shows the tab that plays, or else the one paused last`() {
        val session: EngineSession = mockk(relaxed = true)
        val state = BrowserState(
            tabs = listOf(
                createTab("https://a.example/", id = "paused", engineSession = session)
                    .copy(mediaSessionState = media(MediaSession.PlaybackState.PAUSED, timestamp = 2)),
                createTab("https://b.example/", id = "playing", engineSession = session)
                    .copy(mediaSessionState = media(MediaSession.PlaybackState.PLAYING, timestamp = 1)),
                createTab("https://c.example/", id = "private", private = true, engineSession = session)
                    .copy(mediaSessionState = media(MediaSession.PlaybackState.PLAYING, timestamp = 3)),
                createTab("https://d.example/", id = "asleep")
                    .copy(mediaSessionState = media(MediaSession.PlaybackState.PLAYING, timestamp = 4)),
            ),
        )
        assertEquals("playing", state.homeMedia()?.tabId)

        val onlyPaused = state.copy(tabs = state.tabs.filter { it.id != "playing" })
        assertEquals("paused", onlyPaused.homeMedia()?.tabId)

        val stopped = state.copy(
            tabs = state.tabs.map { it.copy(mediaSessionState = media(MediaSession.PlaybackState.STOPPED, 1)) },
        )
        assertNull(stopped.homeMedia())
    }
}
