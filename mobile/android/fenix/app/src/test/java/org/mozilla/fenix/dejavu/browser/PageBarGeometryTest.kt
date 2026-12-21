/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class PageBarGeometryTest {
    @Test
    fun `only a page behind the navigation buttons determines their contrast`() {
        assertEquals(908, navigationSampleRow(1000, 24, 80, 1000))
        assertEquals(null, navigationSampleRow(1000, 24, 80, 600))
        assertEquals(null, navigationSampleRow(1000, 0, 80, 1000))
    }

    @Test
    fun `the whole top toolbar scrolls away but fixed footers stay above the navigation buttons`() {
        val heights = ScrollingToolbarHeights(top = 80, bottom = 72, navigationBar = 24)

        assertEquals(152, heights.maxHeight)
        assertEquals(80, heights.top)
        assertEquals(48, heights.scrollingBottom)
        assertEquals(24, heights.maxHeight - heights.top - heights.scrollingBottom)
    }

    @Test
    fun `the navigation bar still has room with only a top toolbar`() {
        val heights = ScrollingToolbarHeights(top = 80, bottom = 0, navigationBar = 24)

        assertEquals(104, heights.maxHeight)
        assertEquals(0, heights.scrollingBottom)
    }

    @Test
    fun `hidden system bars leave no extra space`() {
        val heights = ScrollingToolbarHeights(top = 0, bottom = 48, navigationBar = 0)

        assertEquals(48, heights.maxHeight)
        assertEquals(48, heights.scrollingBottom)
    }

    @Test
    fun `the status bar keeps its room above the page while the bars below it scroll away`() {
        val heights = ScrollingToolbarHeights(top = 80, bottom = 72, navigationBar = 24, statusBar = 30)

        assertEquals(50, heights.top)
        assertEquals(122, heights.maxHeight)

        val statusBarOnly = ScrollingToolbarHeights(top = 30, bottom = 72, navigationBar = 24, statusBar = 30)
        assertEquals(0, statusBarOnly.top)
        assertEquals(72, statusBarOnly.maxHeight)
    }

    @Test
    fun `the sample follows the page behind the navigation bar as the top toolbar moves`() {
        assertEquals(908, navigationBarRow(windowHeight = 1000, navigationBar = 24, pageTop = 80, pageHeight = 1000))
        assertEquals(988, navigationBarRow(windowHeight = 1000, navigationBar = 24, pageTop = 0, pageHeight = 1000))
    }

    @Test
    fun `the sample stays on the page when the keyboard covers the navigation bar or it hides`() {
        assertEquals(599, navigationBarRow(windowHeight = 1000, navigationBar = 24, pageTop = 80, pageHeight = 600))
        assertEquals(999, navigationBarRow(windowHeight = 1000, navigationBar = 0, pageTop = 0, pageHeight = 1000))
    }
}
