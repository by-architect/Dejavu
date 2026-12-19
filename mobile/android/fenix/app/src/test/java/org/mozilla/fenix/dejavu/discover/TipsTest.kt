/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.discover

import android.content.Context
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mozilla.components.support.test.robolectric.testContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TipsTest {
    private val owners = mutableListOf<Any>()

    @After
    fun tearDown() {
        owners.forEach(Tips::remove)
        TipScreen.entries.forEach(Tips::hide)
    }

    private fun place(tip: Tip, bounds: Rect = Rect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat())): Any {
        val owner = Any().also(owners::add)
        Tips.place(owner, TipTarget(tip, TipGesture.Tap, tip.text, 0.5f, bounds, WIDTH, HEIGHT, drawsItself = false))
        return owner
    }

    @Test
    fun `the first tip due whose place is in view shows, in the order of the tips`() {
        place(Tip.FOLDER)
        place(Tip.NEW_TAB)

        assertEquals(Tip.NEW_TAB, Tips.pick(TipScreen.HOME, emptySet()))
    }

    @Test
    fun `seen tips and the tips of other screens are left out`() {
        place(Tip.NEW_TAB)
        place(Tip.PAGE_MENU)

        assertNull(Tips.pick(TipScreen.HOME, setOf(Tip.NEW_TAB.key)))
        assertEquals(Tip.PAGE_MENU, Tips.pick(TipScreen.PAGE, emptySet()))
    }

    @Test
    fun `a place cut off by the edge of a list is not in view`() {
        place(Tip.WORKSPACE_NAME, bounds = Rect(0f, 0f, WIDTH.toFloat(), HEIGHT / 2f))

        assertNull(Tips.pick(TipScreen.HOME, emptySet()))
    }

    @Test
    fun `a new target does not replace the current tip until Next`() {
        place(Tip.ESSENTIAL_HOLD)
        val current = Tips.pick(TipScreen.HOME, emptySet())
        place(Tip.WORKSPACE_NAME)

        assertEquals(Tip.ESSENTIAL_HOLD, Tips.pick(TipScreen.HOME, emptySet(), current))
        assertEquals(Tip.WORKSPACE_NAME, Tips.pick(TipScreen.HOME, setOf(Tip.ESSENTIAL_HOLD.key), current))
    }

    @Test
    fun `Next advances one page tip at a time and leaves home tips unread`() {
        val settings = newSettings()
        place(Tip.NEW_TAB)
        place(Tip.PAGE_MENU)
        place(Tip.PAGE_COUNT)
        place(Tip.TAB_BAR_NEW_TAB)

        var current = Tips.pick(TipScreen.PAGE, settings.seenTips.value)
        for (tip in listOf(Tip.PAGE_MENU, Tip.PAGE_COUNT, Tip.TAB_BAR_NEW_TAB)) {
            assertEquals(tip, current)
            settings.markTipSeen(tip.key)
            current = Tips.pick(TipScreen.PAGE, settings.seenTips.value, current)
        }

        assertNull(current)
        assertNull(Tips.pick(TipScreen.PAGE, newSettings().seenTips.value))
        assertEquals(Tip.NEW_TAB, Tips.pick(TipScreen.HOME, settings.seenTips.value))
    }

    @Test
    fun `scrolling the toolbar away does not advance the page tip`() {
        val menu = place(Tip.PAGE_MENU)
        place(Tip.PAGE_COUNT)
        val current = Tips.pick(TipScreen.PAGE, emptySet())

        Tips.remove(menu)

        assertNull(Tips.targetOf(Tip.PAGE_MENU))
        assertEquals(Tip.PAGE_MENU, Tips.pick(TipScreen.PAGE, emptySet(), current))
        assertEquals(Tip.PAGE_COUNT, Tips.pick(TipScreen.PAGE, setOf(Tip.PAGE_MENU.key), current))
    }

    @Test
    fun `the page bubble stays in place without its arrow until the toolbar returns`() {
        val placement = BubblePlacement()
        val toolbar = IntRect(0, 560, 360, 620)
        fun position(place: IntRect?) = BubblePosition(place, margin = 16, top = 24, gap = 6, placement = placement)
            .calculatePosition(IntRect.Zero, IntSize(360, 640), LayoutDirection.Ltr, IntSize(300, 120))

        val before = position(toolbar)
        assertEquals(IntOffset(30, 434), before)
        assertNotNull(placement.arrowX)

        assertEquals(before, position(IntRect(0, 640, 360, 700)))
        assertNull(placement.arrowX)
        assertEquals(before, position(null))
        assertNull(placement.arrowX)

        assertEquals(before, position(toolbar))
        assertNotNull(placement.arrowX)
    }

    @Test
    fun `New features only shows the tips of what came with an update, and Off shows none`() {
        place(Tip.NEW_TAB)
        place(Tip.CLEAR)

        assertEquals(Tip.CLEAR, Tips.pick(TipScreen.HOME, emptySet()) { it.showsIn(TipsMode.NEW_FEATURES, "2.0") })
        assertNull(Tips.pick(TipScreen.HOME, emptySet()) { it.showsIn(TipsMode.NEW_FEATURES, "3.0.0") })
        assertEquals(Tip.NEW_TAB, Tips.pick(TipScreen.HOME, emptySet()) { it.showsIn(TipsMode.ALL, "4.2.0") })
        assertNull(Tips.pick(TipScreen.HOME, emptySet(), Tip.NEW_TAB) { it.showsIn(TipsMode.OFF, "1.0") })
    }

    @Test
    fun `the newest tips are new to every Dejavu that began before them, and a fresh install has none`() {
        assertTrue(Tip.TAB_BAR_NEW_TAB.cameWithUpdate("4.1.0"))
        assertFalse(Tip.TAB_BAR_NEW_TAB.cameWithUpdate("4.2.0"))
        assertTrue(Tip.PAGE_COUNT.cameWithUpdate("4.2.0"))
        Tip.entries.forEach { assertFalse("${it.name} is new to 5.0.0", it.cameWithUpdate("5.0.0")) }
    }

    @Test
    fun `Hide tips counts every tip as seen, and leaves the tips to what updates bring`() {
        val settings = newSettings()
        place(Tip.CLEAR)
        Tips.show(Tip.CLEAR)

        Tips.hideAll(settings)

        assertNull(Tips.shown)
        assertEquals(TipsMode.NEW_FEATURES, settings.tipsMode.value)
        assertEquals(Tip.entries.map { it.key }.toSet(), settings.seenTips.value)
    }

    @Test
    fun `choosing a mode that shows more tips shows the tips closed before once more`() {
        val settings = newSettings()
        place(Tip.PIN)
        settings.markTipSeen(Tip.PIN.key)
        Tips.setMode(settings, TipsMode.OFF)

        Tips.setMode(settings, TipsMode.ALL)

        assertEquals(Tip.PIN, Tips.pick(TipScreen.HOME, settings.seenTips.value))
    }

    @Test
    fun `a menu temporarily hides the tip without marking it seen`() {
        val settings = newSettings()
        place(Tip.WORKSPACES)
        Tips.show(Tip.WORKSPACES)

        Tips.hide(TipScreen.HOME)

        assertNull(Tips.shown)
        assertTrue(settings.seenTips.value.isEmpty())
        assertEquals(Tip.WORKSPACES, Tips.pick(TipScreen.HOME, settings.seenTips.value))
    }

    /** Settings as the app reads them when it starts. */
    private fun newSettings(): DejavuSettings =
        DejavuSettings::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }
            .newInstance(testContext)

    private companion object {
        const val WIDTH = 300
        const val HEIGHT = 60
    }
}
