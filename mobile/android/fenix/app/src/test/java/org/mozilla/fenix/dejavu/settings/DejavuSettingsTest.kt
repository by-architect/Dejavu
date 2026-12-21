/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import android.content.Context
import mozilla.components.support.test.robolectric.testContext
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.actions.CustomAction
import org.mozilla.fenix.dejavu.actions.HttpMethod
import org.mozilla.fenix.dejavu.actions.RowAction
import org.mozilla.fenix.dejavu.actions.TabAction
import org.mozilla.fenix.dejavu.browser.BarsLayout
import org.mozilla.fenix.dejavu.browser.FloatingButtonPlace
import org.mozilla.fenix.dejavu.discover.TipsMode
import org.mozilla.fenix.dejavu.menu.AddressBarButtons
import org.mozilla.fenix.dejavu.ui.AccentColor
import org.mozilla.fenix.dejavu.ui.IconStyle
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DejavuSettingsTest {
    /** Settings as the app reads them when it starts. */
    private fun newSettings(): DejavuSettings =
        DejavuSettings::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }
            .newInstance(testContext)

    @Test
    fun `WhatsApp starts checked on the selection bar and remembers when it is hidden and shown again`() {
        val key = TabAction.WHATSAPP.key
        fun isShown(settings: DejavuSettings) =
            resolveSelectionActions(settings.hiddenSelectionKeys.value, settings.customActions.value).any { it.key == key }

        val settings = newSettings()
        assertTrue(isShown(settings))
        settings.setSelectionAction(key, enabled = false)
        val restored = newSettings()
        assertFalse(isShown(restored))
        restored.setSelectionAction(key, enabled = true)
        assertTrue(isShown(newSettings()))
    }

    @Test
    fun `essential names are optional and independent from hiding essentials`() {
        val settings = newSettings()
        assertFalse(settings.essentialNames.value)
        settings.setEssentialNames(true)
        settings.setEssentialsShown(false)
        assertTrue(newSettings().essentialNames.value)
        settings.setEssentialNames(false)
        assertFalse(newSettings().essentialNames.value)
    }

    @Test
    fun `folding the pinned section is remembered separately for each workspace`() {
        val settings = newSettings()
        assertTrue(settings.collapsedPins.value.isEmpty())
        settings.setPinsCollapsed("home", true)
        settings.setPinsCollapsed("work", true)
        settings.setPinsCollapsed("home", false)
        assertEquals(setOf("work"), newSettings().collapsedPins.value)
    }

    @Test
    fun `essentials per container follow sync until the user chooses`() {
        val settings = newSettings()
        assertFalse(settings.essentialsPerContainer.value)

        settings.setEssentialsPerContainerFromSync(true)
        assertTrue(settings.essentialsPerContainer.value)
        assertTrue(newSettings().essentialsPerContainer.value)

        settings.setEssentialsPerContainer(false)
        settings.setEssentialsPerContainerFromSync(true)
        assertFalse(settings.essentialsPerContainer.value)
        assertFalse(newSettings().essentialsPerContainer.value)
    }

    @Test
    fun `the status bar and the navigation bar show over pages until the user hides them`() {
        val settings = newSettings()
        assertFalse(settings.systemBarsHidden.value)

        settings.setSystemBarsHidden(true)
        assertTrue(settings.systemBarsHidden.value)
        assertTrue(newSettings().systemBarsHidden.value)

        settings.setSystemBarsHidden(false)
        assertFalse(newSettings().systemBarsHidden.value)
    }

    @Test
    fun `full screen view stays as the user left it, and its button where the user dragged it`() {
        val settings = newSettings()
        assertFalse(settings.fullScreenView.value)
        assertEquals(FloatingButtonPlace(), settings.fullScreenButton.value)

        settings.setFullScreenView(true)
        settings.setFullScreenButton(FloatingButtonPlace(atEnd = false, height = 0.2f))
        val read = newSettings()
        assertTrue(read.fullScreenView.value)
        assertEquals(FloatingButtonPlace(atEnd = false, height = 0.2f), read.fullScreenButton.value)

        read.setFullScreenView(false)
        assertFalse(newSettings().fullScreenView.value)
    }

    @Test
    fun `animations and the genie are on until the user turns them off`() {
        val settings = newSettings()
        assertTrue(settings.animations.value)
        assertTrue(settings.genieEffect.value)

        settings.setGenieEffect(false)
        assertTrue(newSettings().animations.value)
        assertFalse(newSettings().genieEffect.value)

        settings.setAnimations(false)
        settings.setGenieEffect(true)
        assertFalse(newSettings().animations.value)
        assertTrue(newSettings().genieEffect.value)
    }

    @Test
    fun `the accent color and the style of icons stay as the user picked them`() {
        val settings = newSettings()
        assertEquals(AccentColor.NEUTRAL, settings.accentColor.value)
        assertEquals(IconStyle.DEJAVU, settings.iconStyle.value)

        settings.setAccentColor(AccentColor.BLUE)
        settings.setIconStyle(IconStyle.FIREFOX)
        assertEquals(AccentColor.BLUE, newSettings().accentColor.value)
        assertEquals(IconStyle.FIREFOX, newSettings().iconStyle.value)
    }

    @Test
    fun `the essentials show until the user hides them, all of them or one by one`() {
        val settings = newSettings()
        assertTrue(settings.essentialsShown.value)
        assertEquals(emptySet<String>(), settings.hiddenEssentials.value)

        settings.setEssentialHidden("a", hidden = true)
        settings.setEssentialHidden("b", hidden = true)
        settings.setEssentialHidden("a", hidden = false)
        settings.setEssentialsShown(false)
        val read = newSettings()
        assertFalse(read.essentialsShown.value)
        assertEquals(setOf("b"), read.hiddenEssentials.value)
    }

    @Test
    fun `the bars keep the layout the user chose, and the address bar the buttons the user chose`() {
        val settings = newSettings()
        assertEquals(BarsLayout.ACTIONS_BAR, settings.barsLayout.value)
        // Next to the actions bar, the address bar starts without buttons; without it, with New tab and Home.
        assertEquals(AddressBarButtons(), settings.addressBarButtonsIn(BarsLayout.ACTIONS_BAR))
        assertEquals(AddressBarButtons("new_tab", "home"), settings.addressBarButtonsIn(BarsLayout.TOP))
        assertEquals(AddressBarButtons("new_tab", "home"), settings.addressBarButtonsIn(BarsLayout.BOTTOM))

        settings.setBarsLayout(BarsLayout.BOTTOM)
        settings.setAddressBarButtons(AddressBarButtons(start = null, end = "share"))
        val read = newSettings()
        assertEquals(BarsLayout.BOTTOM, read.barsLayout.value)
        // Buttons the user chose show in every layout, a side left empty included.
        assertEquals(AddressBarButtons(null, "share"), read.addressBarButtonsIn(BarsLayout.ACTIONS_BAR))
        assertEquals(AddressBarButtons(null, "share"), read.addressBarButtonsIn(BarsLayout.TOP))

        read.resetAddressBarButtons()
        assertNull(newSettings().addressBarButtons.value)
        assertEquals(AddressBarButtons(), newSettings().addressBarButtonsIn(BarsLayout.ACTIONS_BAR))
    }

    @Test
    fun `a deleted custom action leaves the side of the address bar it was on`() {
        val settings = newSettings()
        val action = CustomAction("a", "Karakeep", HttpMethod.POST, "https://example.com", emptyList(), "{}")
        settings.saveCustomAction(action)
        settings.setAddressBarButtons(AddressBarButtons(start = RowAction.keyOf("a"), end = "home"))

        settings.deleteCustomAction("a")

        assertEquals(AddressBarButtons(null, "home"), settings.addressBarButtons.value)
        assertEquals(AddressBarButtons(null, "home"), newSettings().addressBarButtons.value)
    }

    @Test
    fun `custom actions an older Dejavu saved in plain text still load, and saved ones load again`() {
        val action = CustomAction("a", "Karakeep", HttpMethod.POST, "https://example.com", emptyList(), "{}")
        testContext.getSharedPreferences("kaizen_settings", Context.MODE_PRIVATE).edit()
            .putString("custom_actions", JSONArray().put(action.toJson()).toString())
            .commit()

        val settings = newSettings()
        assertEquals(listOf(action), settings.customActions.value)

        val renamed = action.copy(name = "Linkwarden")
        settings.saveCustomAction(renamed)
        assertEquals(listOf(renamed), newSettings().customActions.value)
    }

    @Test
    fun `every tip shows until the user chooses, and a mode that shows more shows the seen tips again`() {
        val settings = newSettings()
        assertEquals(TipsMode.ALL, settings.tipsMode.value)
        settings.markTipsSeen(listOf("split", "pin"))

        settings.setTipsMode(TipsMode.NEW_FEATURES)
        assertEquals(setOf("split", "pin"), settings.seenTips.value)
        settings.setTipsMode(TipsMode.OFF)
        assertEquals(TipsMode.OFF, newSettings().tipsMode.value)
        assertEquals(setOf("split", "pin"), newSettings().seenTips.value)

        settings.setTipsMode(TipsMode.ALL)
        assertTrue(settings.seenTips.value.isEmpty())
        assertTrue(newSettings().seenTips.value.isEmpty())
        assertEquals(TipsMode.ALL, newSettings().tipsMode.value)
    }

    @Test
    fun `tips turned off before there were modes show only what updates bring from then on`() {
        testContext.getSharedPreferences("kaizen_settings", Context.MODE_PRIVATE).edit()
            .putBoolean("tips_enabled", false)
            .putString("seen_tips", "new_tab")
            .commit()

        val settings = newSettings()
        assertEquals(TipsMode.NEW_FEATURES, settings.tipsMode.value)
        assertTrue(settings.seenTips.value.containsAll(listOf("new_tab", "split", "page_menu")))
        assertFalse("page_count_container" in settings.seenTips.value)
        assertFalse("tab_bar_new_tab" in settings.seenTips.value)
        assertEquals(TipsMode.NEW_FEATURES, newSettings().tipsMode.value)
        assertEquals(settings.seenTips.value, newSettings().seenTips.value)
    }

    @Test
    fun `tips left on before there were modes keep showing every tip`() {
        testContext.getSharedPreferences("kaizen_settings", Context.MODE_PRIVATE).edit()
            .putBoolean("tips_enabled", true)
            .putString("seen_tips", "new_tab")
            .commit()

        val settings = newSettings()
        assertEquals(TipsMode.ALL, settings.tipsMode.value)
        assertEquals(setOf("new_tab"), settings.seenTips.value)
    }
}
