/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.discover

import android.content.Context
import androidx.compose.ui.geometry.Rect
import mozilla.components.support.test.robolectric.testContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        Tips.show(null)
    }

    private fun place(tip: Tip, bounds: Rect = Rect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat())) {
        val owner = Any().also(owners::add)
        Tips.place(owner, TipTarget(tip, TipGesture.Tap, tip.text, 0.5f, bounds, WIDTH, HEIGHT, drawsItself = false))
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
    fun `the tip showing stays while its place is in view, also when an earlier one comes due`() {
        place(Tip.ESSENTIAL_HOLD)
        Tips.show(Tips.pick(TipScreen.HOME, emptySet()))
        place(Tip.WORKSPACE_NAME)

        assertEquals(Tip.ESSENTIAL_HOLD, Tips.pick(TipScreen.HOME, emptySet()))
    }

    @Test
    fun `a tip done closes and does not come back`() {
        place(Tip.SPLIT)
        Tips.show(Tip.SPLIT)

        Tips.done(Tip.SPLIT)

        assertNull(Tips.shown)
        assertNull(Tips.pick(TipScreen.HOME, emptySet()))
    }

    @Test
    fun `New features only shows the tips of what came with an update, and Off shows none`() {
        place(Tip.NEW_TAB)
        place(Tip.CLEAR)

        assertEquals(Tip.CLEAR, Tips.pick(TipScreen.HOME, emptySet()) { it.showsIn(TipsMode.NEW_FEATURES, "2.0") })
        assertNull(Tips.pick(TipScreen.HOME, emptySet()) { it.showsIn(TipsMode.NEW_FEATURES, "3.0.0") })
        assertEquals(Tip.NEW_TAB, Tips.pick(TipScreen.HOME, emptySet()) { it.showsIn(TipsMode.ALL, "4.2.0") })
        assertNull(Tips.pick(TipScreen.HOME, emptySet()) { it.showsIn(TipsMode.OFF, "1.0") })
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
        Tips.done(Tip.PIN)
        Tips.setMode(settings, TipsMode.OFF)

        Tips.setMode(settings, TipsMode.ALL)

        assertEquals(Tip.PIN, Tips.pick(TipScreen.HOME, settings.seenTips.value))
    }

    @Test
    fun `a tip put off before it could be read comes back`() {
        place(Tip.WORKSPACES)
        Tips.show(Tip.WORKSPACES)

        Tips.putOff(Tip.WORKSPACES)

        assertNull(Tips.shown)
        assertEquals(Tip.WORKSPACES, Tips.pick(TipScreen.HOME, emptySet()))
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
