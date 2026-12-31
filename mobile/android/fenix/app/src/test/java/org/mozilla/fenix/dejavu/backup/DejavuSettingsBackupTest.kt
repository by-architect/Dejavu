/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.StateFlow
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.actions.ActionPlace
import org.mozilla.fenix.dejavu.actions.CustomAction
import org.mozilla.fenix.dejavu.actions.HttpMethod
import org.mozilla.fenix.dejavu.actions.SwipeDirection
import org.mozilla.fenix.dejavu.actions.TabAction
import org.mozilla.fenix.dejavu.browser.BarsLayout
import org.mozilla.fenix.dejavu.browser.FloatingButtonPlace
import org.mozilla.fenix.dejavu.browser.LoadingColorsChoice
import org.mozilla.fenix.dejavu.containers.ContainerPick
import org.mozilla.fenix.dejavu.discover.TipsMode
import org.mozilla.fenix.dejavu.history.HistoryGrouping
import org.mozilla.fenix.dejavu.menu.AddressBarButtons
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.settings.SidebarLook
import org.mozilla.fenix.dejavu.settings.TabSort
import org.mozilla.fenix.dejavu.ui.AccentColor
import org.mozilla.fenix.dejavu.ui.IconStyle
import org.mozilla.fenix.dejavu.workspaces.WorkspaceLockTime
import org.robolectric.RobolectricTestRunner

/** Every setting of Dejavu a backup holds comes back as it was once the backup is restored, see [BackupStores.DEJAVU]. */
@RunWith(RobolectricTestRunner::class)
class DejavuSettingsBackupTest {
    private val prefs
        get() = testContext.getSharedPreferences("kaizen_settings", Context.MODE_PRIVATE)

    /** Settings as the app reads them when it starts. */
    private fun newSettings(): DejavuSettings =
        DejavuSettings::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }
            .newInstance(testContext)

    /** The value of every setting, by the name of its flow. */
    private fun values(settings: DejavuSettings): Map<String, Any?> =
        DejavuSettings::class.java.methods
            .filter { it.parameterCount == 0 && StateFlow::class.java.isAssignableFrom(it.returnType) }
            .associate { it.name to (it.invoke(settings) as StateFlow<*>).value }

    @Before
    fun setUp() {
        prefs.edit(commit = true) { clear() }
    }

    @Test
    fun `every setting comes back from a backup`() {
        val defaults = values(newSettings())
        val settings = newSettings().apply {
            setSidebarLook(SidebarLook(rowHeight = 40, showSiteIcons = false, showPinButtons = false))
            setShortcut("new_tab", "ctrl+shift+n")
            setTabSleepMinutes(45)
            setAwakeTabLimit(3)
            setWorkspaceLockTime(WorkspaceLockTime.entries.last())
            setTipsMode(TipsMode.entries.last())
            markTipSeen("pin")
            markNewThingSeen("backup")
            historyGrouping = HistoryGrouping.FOLDER
            setRowAction(ActionPlace.PINNED_ROWS, TabAction.SLEEP.key, enabled = true)
            setRowAction(ActionPlace.FOLDER_ROWS, TabAction.CLOSE.key, enabled = true)
            setTemporaryContainersByDefault(true)
            setExternalLinkWorkspace("w2")
            setExternalLinkContainer(ContainerPick.Temporary)
            setExternalLinkAsk(true)
            setEssentialsPerContainer(true)
            setMoreMenuRows(listOf(listOf("share", "find")))
            amoledDisabledHosts = setOf("example.org", "example.com")
            setMoreMenuEditHidden(true)
            setSystemBarsHidden(true)
            setMatchPageColor(false)
            setFullScreenView(true)
            setFullScreenButton(FloatingButtonPlace(atEnd = false, height = 0.25f))
            setAnimations(false)
            setGenieEffect(false)
            setHighRefreshRate(false)
            setAccentColor(AccentColor.entries.last())
            setIconStyle(IconStyle.entries.last())
            setLoadingColors(LoadingColorsChoice.entries.last())
            setLoadingCustomColors(listOf(0xFF112233.toInt(), 0xFF445566.toInt()))
            setEssentialsShown(false)
            setEssentialNames(true)
            setRowAction(ActionPlace.UNPINNED_ROWS, TabAction.CLOSE.key, enabled = false)
            setTabSort("qa", TabSort.LAST_USED)
            setPinsCollapsed("qa", true)
            setEssentialHidden("e1", hidden = true)
            setBarsLayout(BarsLayout.entries.last())
            setHomeSearchAtBottom(true)
            setSwipeAction(SwipeDirection.RIGHT, TabAction.PIN.key)
            setSwipeAction(SwipeDirection.LEFT, TabAction.CLOSE.key)
            setHomeMediaPlayer(false)
            setAddressBarButtons(AddressBarButtons(start = "reload", end = null))
            setActionsBar(listOf("share", "home"))
            setSelectionAction(TabAction.PIN.key, enabled = false)
        }
        val before = values(settings)
        val changed = before.filter { (name, value) -> defaults[name] != value }.keys
        // Nearly every setting was changed, so the comparison below means something.
        assertTrue("Only $changed changed", changed.size >= before.size - 4)

        val snapshot = PrefsSnapshot.take(BackupStores.DEJAVU, prefs)
        prefs.edit(commit = true) { clear() }
        assertEquals(defaults - "welcomeSeen", values(newSettings()) - "welcomeSeen")

        PrefsSnapshot.restore(BackupStores.DEJAVU, prefs, snapshot)
        val after = values(newSettings())

        assertEquals(before - "customActions" - "welcomeSeen", after - "customActions" - "welcomeSeen")
        assertEquals(HistoryGrouping.FOLDER, newSettings().historyGrouping)
        assertEquals(setOf("example.org", "example.com"), newSettings().amoledDisabledHosts)
        assertEquals(TabSort.LAST_USED, newSettings().tabSort("qa"))
    }

    @Test
    fun `old menus gain the page shortcuts once and remember their removal`() {
        prefs.edit { putString("more_menu_rows", """[["share","private_tab"]]""") }
        val upgraded = newSettings()
        assertEquals(listOf("share", "private_tab", "amoled_pages"), upgraded.moreMenuRows.value.flatten())
        upgraded.removeFromMoreMenu("amoled_pages")
        upgraded.removeFromMoreMenu("private_tab")
        assertEquals(listOf(listOf("share")), newSettings().moreMenuRows.value)
    }

    @Test
    fun `an empty action list clears both encrypted and legacy storage before restart`() {
        val action = CustomAction("id", "Example", HttpMethod.GET, "https://example.org", emptyList(), "")
        assertTrue(newSettings().replaceCustomActions(listOf(action)))
        val restarted = newSettings()
        assertEquals(listOf(action), restarted.customActions.value)
        prefs.edit(commit = true) { putString("custom_actions", "[${action.toJson()}]") }
        assertTrue(restarted.replaceCustomActions(emptyList()))
        assertTrue(newSettings().customActions.value.isEmpty())
        assertTrue(!prefs.contains("custom_actions"))
    }

    @Test
    fun `restoring keeps what Dejavu did once on this phone`() {
        prefs.edit(commit = true) {
            putInt("defaults_version", 11)
            putString("ublock_origin", "done")
            putBoolean("welcome_seen", true)
        }
        val snapshot = PrefsSnapshot.take(BackupStores.DEJAVU, prefs)
        assertTrue(snapshot.keys.none { it in setOf("defaults_version", "ublock_origin", "welcome_seen") })

        prefs.edit(commit = true) { putInt("defaults_version", 12) }
        PrefsSnapshot.restore(BackupStores.DEJAVU, prefs, mapOf("defaults_version" to 1, "bars_layout" to "top"))

        assertEquals(12, prefs.getInt("defaults_version", 0))
        assertEquals("done", prefs.getString("ublock_origin", null))
        assertEquals("top", prefs.getString("bars_layout", null))
    }
}
