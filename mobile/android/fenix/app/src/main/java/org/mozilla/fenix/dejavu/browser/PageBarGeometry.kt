/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

/**
 * The top toolbar scrolls away with its status bar padding. Gecko keeps fixed footers above the navigation
 * buttons by including their height in [maxHeight] even when there is no bottom toolbar.
 */
internal class ScrollingToolbarHeights(val top: Int, bottom: Int, navigationBar: Int) {
    val scrollingBottom = (bottom - navigationBar).coerceAtLeast(0)
    val maxHeight = top + scrollingBottom + navigationBar
}

/** The page row behind the middle of the navigation bar, or the nearest visible row. */
internal fun navigationBarRow(windowHeight: Int, navigationBar: Int, pageTop: Int, pageHeight: Int): Int =
    (windowHeight - navigationBar / 2 - pageTop).coerceIn(0, (pageHeight - 1).coerceAtLeast(0))

internal fun navigationSampleRow(windowHeight: Int, navigationBar: Int, pageTop: Int, pageHeight: Int): Int? =
    (windowHeight - navigationBar / 2 - pageTop).takeIf { navigationBar > 0 && it in 0 until pageHeight }
