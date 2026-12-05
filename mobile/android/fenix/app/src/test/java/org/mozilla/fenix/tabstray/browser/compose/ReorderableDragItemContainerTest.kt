/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.tabstray.browser.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReorderableDragItemContainerTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun `items removed while they fade out stay drawn under the items that took their place`() {
        assertTrue(oldPixelsAfterReplacingItems(fadesOutWhenRemoved = true) > 0)
    }

    @Test
    fun `items removed without fading out are not drawn any more`() {
        assertEquals(0, oldPixelsAfterReplacingItems(fadesOutWhenRemoved = false))
    }

    /**
     * Replaces every red item of a row with a blue one, then counts the red pixels still drawn a couple of frames
     * later, while a fade would still be going on.
     */
    private fun oldPixelsAfterReplacingItems(fadesOutWhenRemoved: Boolean): Int {
        var items by mutableStateOf(listOf("old-1", "old-2", "old-3"))
        composeTestRule.setContent { TestRow(items, fadesOutWhenRemoved) }
        composeTestRule.waitForIdle()
        // The red items are drawn before they go, which also shows that pictures of the row have them.
        assertTrue(redPixels() > 0)

        composeTestRule.mainClock.autoAdvance = false
        items = listOf("new-1", "new-2", "new-3")
        Snapshot.sendApplyNotifications()
        repeat(FRAMES_AFTER_REPLACING) { composeTestRule.mainClock.advanceTimeByFrame() }
        composeTestRule.onNodeWithTag("new-1").assertExists()
        composeTestRule.onNodeWithTag("old-1").assertDoesNotExist()
        return redPixels()
    }

    private fun redPixels(): Int {
        val pixels = composeTestRule.onRoot().captureToImage().toPixelMap()
        var red = 0
        for (x in 0 until pixels.width) {
            for (y in 0 until pixels.height) {
                val color = pixels[x, y]
                if (color.red > RED_MIN && color.green < OTHER_MAX && color.blue < OTHER_MAX) red++
            }
        }
        return red
    }

    @Composable
    private fun TestRow(items: List<String>, fadesOutWhenRemoved: Boolean) {
        val listState = rememberLazyListState()
        val reorderState =
            createListReorderState(listState = listState, onMove = { _, _ -> }, ignoredItems = emptyList())
        Box(modifier = Modifier.background(Color.White)) {
            LazyRow(state = listState) {
                itemsIndexed(items = items, key = { _, item -> item }) { index, item ->
                    ReorderableDragItemContainer(
                        state = reorderState,
                        key = item,
                        position = index,
                        fadesOutWhenRemoved = fadesOutWhenRemoved,
                    ) {
                        Box(
                            modifier =
                                Modifier.size(40.dp)
                                    .testTag(item)
                                    .background(if (item.startsWith("old")) Color.Red else Color.Blue),
                        )
                    }
                }
            }
        }
    }

    private companion object {
        const val FRAMES_AFTER_REPLACING = 2
        const val RED_MIN = 0.6f
        const val OTHER_MAX = 0.4f
    }
}
