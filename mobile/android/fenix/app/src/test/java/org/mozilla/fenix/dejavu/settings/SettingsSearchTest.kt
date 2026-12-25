/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import kotlinx.coroutines.test.runTest
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R
import org.mozilla.fenix.settings.settingssearch.DefaultFenixSettingsIndexer
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class SettingsSearchTest {
    private val resolve: (Int) -> String = testContext::getString

    private fun finds(query: String, key: Int) = resolve(key) in SettingsSearch.matchingKeys(query, resolve)

    @Test
    fun `link options follow YouTube visibility and identify the right setting`() = runTest {
        val keys = SettingsSearch.youtubeLinkOptions(resolve).keys
        var hidden = keys
        val indexer = DefaultFenixSettingsIndexer(testContext, excludedPreferenceKeys = { hidden })
        val ask = resolve(R.string.preferences_open_links_in_apps_ask)
        indexer.indexAllSettings()
        assertEquals(1, indexer.getSettingsWithQuery(ask).count { it.title == ask })
        assertTrue(indexer.indexedSettings().none { it.preferenceKey in keys })

        hidden = emptySet()
        indexer.indexAllSettings()
        val youtube = indexer.indexedSettings().filter { it.preferenceKey in keys }
        assertEquals(keys, youtube.map { it.preferenceKey }.toSet())
        val label = resolve(R.string.preferences_open_links_in_youtube)
        for ((key, option) in listOf(
            R.string.pref_key_open_links_in_youtube_always to R.string.preferences_open_links_in_apps_always,
            R.string.pref_key_open_links_in_youtube_ask to R.string.preferences_open_links_in_apps_ask,
            R.string.pref_key_open_links_in_youtube_never to R.string.preferences_open_links_in_apps_never,
        )) {
            val item = indexer.getSettingsWithQuery(resolve(option)).single { it.preferenceKey == resolve(key) }
            assertEquals("$label · ${resolve(option)}", item.title)
        }
        assertEquals(2, indexer.getSettingsWithQuery(ask).map { it.title }.distinct().size)
    }

    @Test
    fun `searching for backup opens Back up and restore directly`() = runTest {
        val indexer = DefaultFenixSettingsIndexer(testContext)
        indexer.indexAllSettings()

        val key = resolve(R.string.pref_key_dejavu_backup)
        for (query in listOf("backup", " Backups ", resolve(R.string.dejavu_settings_backup))) {
            val item = indexer.getSettingsWithQuery(query).single { it.preferenceKey == key }
            assertEquals(R.id.dejavu_backup_graph, SettingsSearch.screenFor(item, resolve))
        }
    }

    @Test
    fun `secure DNS searches open the replacement tracking protection screen`() = runTest {
        val indexer = DefaultFenixSettingsIndexer(testContext)
        indexer.indexAllSettings()

        val key = resolve(R.string.pref_key_dejavu_tracking_protection)
        for (query in listOf("DNS", "DoH", "DNS over HTTPS", "secure DNS", "HTTPS üzerinden DNS", "GÜVENLİ DNS")) {
            val item = indexer.getSettingsWithQuery(query).single { it.preferenceKey == key }
            assertEquals(R.id.dejavu_tracking_protection_graph, SettingsSearch.screenFor(item, resolve))
        }
    }

    @Test
    @Config(qualifiers = "de")
    fun `the translated DNS label finds tracking protection`() = runTest {
        val indexer = DefaultFenixSettingsIndexer(testContext)
        indexer.indexAllSettings()
        val query = resolve(R.string.preference_doh_title)
        val key = resolve(R.string.pref_key_dejavu_tracking_protection)
        assertTrue(indexer.getSettingsWithQuery(query).any { it.preferenceKey == key })
    }

    @Test
    fun `searching for pure black opens the OLED choice in Customize`() = runTest {
        val indexer = DefaultFenixSettingsIndexer(testContext)
        indexer.indexAllSettings()

        for (query in listOf("oled", " AMOLED ", "pure black", "black", "darkest")) {
            val results = indexer.getSettingsWithQuery(query)
            val item = results.single { it.preferenceKey == resolve(R.string.pref_key_oled_theme) }
            assertEquals(R.id.customizationFragment, SettingsSearch.screenFor(item, resolve))
            assertFalse(results.any { it.preferenceKey == resolve(R.string.pref_key_light_theme) })
        }
    }

    @Test
    fun `other words find the setting they stand for`() {
        assertTrue(finds("freeze", R.string.pref_key_dejavu_tab_sleep))
        assertTrue(finds("arc", R.string.pref_key_dejavu_tabs_workspaces))
        assertTrue(finds("night", R.string.pref_key_light_theme))
        assertTrue(finds("Brave", R.string.pref_key_dejavu_tabs_import_export))
        assertTrue(finds("Chrome", R.string.pref_key_dejavu_tabs_import_export))
        assertTrue(finds("Firefox", R.string.pref_key_dejavu_tabs_import_export))
    }

    @Test
    fun `the beginning of a word is enough, in any case and with spaces around`() {
        assertTrue(finds("  Free ", R.string.pref_key_dejavu_tab_sleep))
        assertTrue(finds("WORKSP", R.string.pref_key_dejavu_tabs_workspaces))
    }

    @Test
    fun `other words do not find other settings`() {
        assertFalse(finds("freeze", R.string.pref_key_dejavu_containers))
        assertFalse(finds("arc", R.string.pref_key_dejavu_tab_sleep))
    }

    @Test
    fun `a single letter or nothing finds no setting`() {
        assertTrue(SettingsSearch.synonymKeys("f").isEmpty())
        assertTrue(SettingsSearch.synonymKeys("   ").isEmpty())
        assertTrue(SettingsSearch.synonymKeys("zzzz").isEmpty())
    }

    @Test
    fun `every word of the table finds its settings`() {
        SettingsSearch.SYNONYMS.forEach { (words, keys) ->
            words.forEach { assertTrue("$it finds nothing", SettingsSearch.synonymKeys(it).containsAll(keys)) }
        }
    }
}
