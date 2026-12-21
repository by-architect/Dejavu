/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.mockk.every
import io.mockk.mockk
import java.io.File
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupStoresTest {
    /**
     * Every preferences file Dejavu's code opens has to be in a backup or be left out on purpose, see
     * [BackupStores]. A new setting saved in a new file fails here until it is.
     */
    @Test
    fun `every preferences file of Dejavu is backed up or left out on purpose`() {
        val sources = File("src/main/java/org/mozilla/fenix/dejavu")
        assertTrue("Dejavu's sources are not at ${sources.absolutePath}", sources.isDirectory)
        val names = Regex(
            "(?:getSharedPreferences\\(\\s*\"([^\"]+)\"|(?:PREFS_NAME|SECRETS_NAME|SETTINGS_PREFERENCES)\\s*=\\s*\"([^\"]+)\")",
        )
        val found = sources.walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            names.findAll(file.readText()).map { match -> match.groupValues.drop(1).first { it.isNotEmpty() } to file.name }
        }.toList()
        assertTrue(found.isNotEmpty())
        val backedUp = BackupStores.PREFS.map { it.fileName(testContext) }.toSet()
        val known = backedUp + BackupStores.OWN_SECTIONS.keys + BackupStores.LEFT_OUT.keys
        val unknown = found.filter { (name, _) -> name !in known }
        assertTrue("Not in a backup, nor left out on purpose: $unknown", unknown.isEmpty())
    }

    @Test
    fun `the state Firefox keeps of this install is left out of its settings`() {
        listOf(
            "pref_key_app_cold_start_count",
            "pref_key_is_first_run",
            "pref_key_nimbus_last_fetch",
            "pref_key_last_set_as_default_prompt_shown_time",
            "pref_key_last_known_power_save_mode",
            "pref_key_search_widget_ids",
            "pref_key_terms_accepted",
            "pref_key_distribution_id",
            "pref_key_should_migrate_wallpaper_card_colors",
            "pref_key_continuous_onboarding_day_five_completed_timestamp",
            "pref_key_number_of_set_as_default_prompt_shown_times",
            "pref_key_growth_usage_time",
            "pref_key_removed_default_pinned_top_sites_migrated",
            "pref_key_open_private_tabs_count",
            "pref_key_last_home_activity_time",
            "pref_key_crash_reporting_cutoff_date_2026_08_18",
            "pref_key_mobile_bookmarks_size",
            "pref_key_num_font_list_sent",
            "pref_key_contile_context_id",
            "pref_key_hidden_engines_restored",
            "pref_key_times_app_opened",
            "pref_key_onboarding_completed_timestamp",
            "pref_key_app_launch_count",
            "pref_key_deleted_legacy_pocket_database",
            "pref_key_is_first_splash_screen_shown",
            "pref_key_has_shown_tab_swipe_cfr",
            "pref_key_sync_device_name",
            "pref_key_default_browser",
            "pref_key_utm_source",
            "pref_key_is_user_meta_attributed",
        ).forEach { assertTrue(it, BackupStores.isFenixDeviceKey(it)) }
    }

    @Test
    fun `Firefox's settings are kept`() {
        listOf(
            "pref_key_toolbar_bottom",
            "pref_key_dark_theme",
            "pref_key_follow_device_theme",
            "pref_key_tracking_protection_custom_cookies_select",
            "pref_key_tracking_protection_strict_default",
            "pref_key_doh_settings_mode",
            "pref_key_doh_provider_uri",
            "pref_key_privacy_enable_global_privacy_control",
            "pref_key_show_search_suggestions",
            "pref_key_should_show_custom_tab_extensions",
            "pref_key_telemetry",
            "pref_key_daily_usage_ping",
            "pref_key_experimentation_v2",
            "pref_key_current_wallpaper",
            "pref_key_link_sharing",
            "pref_key_inactive_tabs",
            "pref_key_close_tabs_after_one_week",
            "pref_key_https_only_in_all_tabs",
            "pref_key_tab_strip_show",
            "pref_key_website_pull_to_refresh",
            "pref_key_dejavu_bookmark_keyword_urls",
            "pref_key_dejavu_bars_bottom",
            "pref_key_dejavu_loading_colors_custom",
            "pref_key_mouse_support",
            "pref_key_open_links_in_a_private_tab",
            "pref_key_autofill_logins",
            "pref_key_show_top_sites",
            "pref_key_accessibility_font_scale",
            "pref_key_downloads_clean_up_files_automatically",
        ).forEach { assertFalse(it, BackupStores.isFenixDeviceKey(it)) }
    }

    @Test
    fun `a failed write cannot be reported as restored`() {
        val preferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        every { preferences.edit() } returns editor
        every { preferences.all } returns mutableMapOf("old" to true)
        every { editor.remove("old") } returns editor
        every { editor.putBoolean("animations", false) } returns editor
        every { editor.commit() } returns false

        assertThrows(IllegalStateException::class.java) {
            PrefsSnapshot.restore(BackupStores.DEJAVU, preferences, mapOf("animations" to false))
        }
    }

    @Test
    fun `an empty store resets user preferences and keeps device state`() {
        val preferences = testContext.getSharedPreferences("empty_snapshot", Context.MODE_PRIVATE)
        preferences.edit(commit = true) {
            putBoolean("welcome_seen", true)
            putBoolean("animations", false)
        }
        PrefsSnapshot.restore(BackupStores.DEJAVU, preferences, emptyMap())
        assertEquals(mapOf("welcome_seen" to true), preferences.all)
    }

    @Test
    fun `a snapshot keeps the settings with their types and restoring keeps what belongs to this phone`() {
        val store = PrefsStore("test", { "backup_stores_test" }, isDeviceKey = { it.startsWith("device_") })
        val preferences = testContext.getSharedPreferences("backup_stores_test", Context.MODE_PRIVATE)
        preferences.edit(commit = true) {
            clear()
            putBoolean("on", true)
            putInt("count", 3)
            putLong("big", 1L shl 40)
            putFloat("ratio", 0.6f)
            putString("text", "Dejavu")
            putStringSet("set", setOf("a", "b"))
            putString("device_id", "here")
        }

        val snapshot = PrefsSnapshot.take(store, preferences)
        assertEquals(
            mapOf("on" to true, "count" to 3, "big" to (1L shl 40), "ratio" to 0.6f, "text" to "Dejavu", "set" to setOf("a", "b")),
            snapshot,
        )

        preferences.edit(commit = true) {
            putString("gone", "removed by the restore")
            putString("device_id", "still here")
            putInt("count", 99)
        }
        PrefsSnapshot.restore(store, preferences, snapshot + ("device_other" to "from the backup"))

        assertEquals(snapshot + ("device_id" to "still here"), preferences.all)
        assertTrue(preferences.all["count"] is Int)
        assertTrue(preferences.all["big"] is Long)
        assertTrue(preferences.all["ratio"] is Float)
    }
}
