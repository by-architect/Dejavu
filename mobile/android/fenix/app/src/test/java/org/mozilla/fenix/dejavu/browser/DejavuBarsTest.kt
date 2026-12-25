/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import androidx.compose.ui.graphics.Color
import mozilla.components.compose.base.theme.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.fenix.dejavu.ui.DejavuColors

class DejavuBarsTest {
    @Test
    fun `pure black keeps the browser bars opaque while dark lets the page show through`() {
        val oled = checkNotNull(DejavuColors.colorScheme(Theme.Oled))
        assertEquals(Color.Black, oled.background)
        assertEquals(Color.Black, DejavuToolbar.glass(oled).surface)
        assertEquals(Color.Black, DejavuToolbar.glass(oled).surfaceContainerHigh)
        assertEquals(Color.Black, DejavuToolbar.barColor(oled))

        val dark = checkNotNull(DejavuColors.colorScheme(Theme.Dark))
        assertEquals(dark.surfaceContainerHigh, DejavuToolbar.glass(dark).surfaceContainerHigh)
        assertTrue(DejavuToolbar.barColor(dark).alpha < 1f)
    }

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
