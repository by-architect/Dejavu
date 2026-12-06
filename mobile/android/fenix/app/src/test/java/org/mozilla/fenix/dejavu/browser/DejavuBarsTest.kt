/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class DejavuBarsTest {
    @Test
    fun `pages start below the status bar, the tab bar and the address bar above them`() {
        assertEquals(STATUS + TAB_BAR + ADDRESS, BarsLayout.ACTIONS_BAR.roomAbovePages(STATUS, TAB_BAR, ADDRESS))
        assertEquals(STATUS + TAB_BAR + ADDRESS, BarsLayout.TOP.roomAbovePages(STATUS, TAB_BAR, ADDRESS))
        assertEquals(STATUS + ADDRESS, BarsLayout.TOP.roomAbovePages(STATUS, tabBar = 0, addressBar = ADDRESS))
    }

    @Test
    fun `with the address bar below pages, a tab bar above them still takes its room there`() {
        assertEquals(STATUS + TAB_BAR, BarsLayout.BOTTOM.roomAbovePages(STATUS, TAB_BAR, ADDRESS))
        assertEquals(STATUS, BarsLayout.BOTTOM.roomAbovePages(STATUS, tabBar = 0, addressBar = ADDRESS))
    }

    private companion object {
        const val STATUS = 72
        const val TAB_BAR = 157
        const val ADDRESS = 180
    }
}
