/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class PullToSearchTest {
    private lateinit var pull: PullToSearch
    private var searches = 0
    private var readies = 0

    @Before
    fun setup() {
        // The pull settles back at once, as the clock never waits for a frame.
        pull = PullToSearch(CoroutineScope(Dispatchers.Unconfined + InstantFrames), THRESHOLD)
        pull.onSearch = { searches++ }
        pull.onReady = { readies++ }
    }

    private fun drag(dy: Float, consumedByTabs: Float = 0f, source: NestedScrollSource = NestedScrollSource.UserInput) =
        pull.connection.onPostScroll(Offset(0f, consumedByTabs), Offset(0f, dy - consumedByTabs), source)

    private fun letGo() = runBlocking { pull.connection.onPreFling(Velocity.Zero) }

    @Test
    fun `a swipe down from the top pulls the mark at half its speed, and letting go once it is whole searches`() {
        assertEquals(Offset(0f, 2 * THRESHOLD), drag(2 * THRESHOLD))
        assertEquals(THRESHOLD, pull.distance)
        assertEquals(1f, pull.progress)
        assertEquals(1, readies)

        letGo()

        assertEquals(1, searches)
        assertEquals(0f, pull.distance)
    }

    @Test
    fun `letting go before the mark is whole does not search`() {
        drag(THRESHOLD)
        assertEquals(0.5f, pull.progress)

        letGo()

        assertEquals(0, searches)
        assertEquals(0f, pull.distance)
    }

    @Test
    fun `a swipe that scrolled the tabs up to their top does not pull, the next one does`() {
        drag(dy = 300f, consumedByTabs = 250f)
        assertEquals(Offset.Zero, drag(dy = 100f))
        assertEquals(0f, pull.distance)
        letGo()

        drag(dy = 100f)

        assertEquals(50f, pull.distance)
    }

    @Test
    fun `moving back up takes the pull back before the tabs scroll`() {
        drag(120f)

        val taken = pull.connection.onPreScroll(Offset(0f, -40f), NestedScrollSource.UserInput)

        assertEquals(Offset(0f, -40f), taken)
        assertEquals(40f, pull.distance)

        val rest = pull.connection.onPreScroll(Offset(0f, -200f), NestedScrollSource.UserInput)

        assertEquals(Offset(0f, -80f), rest)
        assertEquals(0f, pull.distance)
    }

    @Test
    fun `a fling reaching the top does not pull`() {
        assertEquals(Offset.Zero, drag(200f, source = NestedScrollSource.SideEffect))
        assertEquals(0f, pull.distance)
    }

    @Test
    fun `nothing pulls while it is off, as while tabs are selected`() {
        pull.enabled = false

        assertEquals(Offset.Zero, drag(200f))
        letGo()

        assertEquals(0, searches)
    }

    private object InstantFrames : MonotonicFrameClock {
        private var time = 0L

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            time += FRAME_NANOS
            return onFrame(time)
        }
    }

    private companion object {
        const val THRESHOLD = 100f
        const val FRAME_NANOS = 16_000_000L
    }
}
