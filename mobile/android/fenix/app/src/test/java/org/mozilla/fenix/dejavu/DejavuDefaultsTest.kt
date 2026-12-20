/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.mockk.every
import mozilla.components.browser.state.search.SearchEngine
import mozilla.components.concept.engine.Engine
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.browser.ProtectedTabs
import org.mozilla.fenix.dejavu.browser.ProtectionSettings
import org.mozilla.fenix.dejavu.browser.SiteFixes
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.helpers.perf.TestStrictModeManager
import org.mozilla.fenix.utils.Settings
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DejavuDefaultsTest {
    private lateinit var settings: Settings

    @Before
    fun setup() {
        settings = Settings(testContext)
        every { testContext.components.settings } returns settings
    }

    @Test
    fun `a fresh install allows embedded content and keeps all site fixes on`() {
        every { testContext.components.strictMode } returns TestStrictModeManager()
        val protections = ProtectionSettings(testContext, settings)

        DejavuDefaults.applyOnce(testContext)

        assertTrue(settings.shouldUseTrackingProtection)
        assertTrue(settings.useCustomTrackingProtection)
        assertFalse(settings.useStrictTrackingProtection)
        assertEquals(ProtectedTabs.OFF, protections.trackingContent)
        assertFalse(protections.blockCrossSiteCookies)
        assertEquals(ProtectedTabs.OFF, protections.suspectedFingerprinters)
        assertEquals(SiteFixes.ALL, protections.siteFixes)
    }

    @Test
    fun `updating and reopening Dejavu keep individual tracking choices`() {
        val prefs = testContext.getSharedPreferences("kaizen_settings", Context.MODE_PRIVATE)
        prefs.edit { putInt("defaults_version", 11) }
        val protections = ProtectionSettings(testContext, settings)
        protections.takeOverTrackingProtection()
        protections.trackingContent = ProtectedTabs.PRIVATE
        protections.blockCrossSiteCookies = true
        protections.suspectedFingerprinters = ProtectedTabs.ALL
        protections.siteFixes = SiteFixes.MAJOR

        repeat(2) {
            DejavuDefaults.applyOnce(testContext)

            assertEquals(ProtectedTabs.PRIVATE, protections.trackingContent)
            assertTrue(protections.blockCrossSiteCookies)
            assertEquals(ProtectedTabs.ALL, protections.suspectedFingerprinters)
            assertEquals(SiteFixes.MAJOR, protections.siteFixes)
        }
    }

    @Test
    fun `updates from before individual controls keep the old tracking defaults`() {
        val prefs = testContext.getSharedPreferences("kaizen_settings", Context.MODE_PRIVATE)
        prefs.edit { putInt("defaults_version", 9) }

        DejavuDefaults.applyOnce(testContext)

        val protections = ProtectionSettings(testContext, settings)
        assertEquals(ProtectedTabs.ALL, protections.trackingContent)
        assertEquals(ProtectedTabs.PRIVATE, protections.suspectedFingerprinters)
    }

    @Test
    fun `a new install starts with DNS over HTTPS off and no update notice`() {
        assertEquals(Engine.DohSettingsMode.OFF, settings.getDohSettingsMode())
        assertFalse(DejavuDefaults.takeDnsNotice(testContext))
    }

    @Test
    fun `checking the DNS notice on the home screen does not reopen preferences`() {
        DejavuSettings.get(testContext)
        val home = object : ContextWrapper(testContext) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
                error("The home screen already loaded its preferences")
        }

        assertFalse(DejavuDefaults.takeDnsNotice(home))
    }

    @Test
    fun `updating turns off every DNS mode once and keeps later choices`() {
        val prefs = testContext.getSharedPreferences("kaizen_settings", Context.MODE_PRIVATE)
        Engine.DohSettingsMode.entries.forEach { previous ->
            prefs.edit { putInt("defaults_version", 11) }
            settings.setDohSettingsMode(previous)
            DejavuDefaults.applyOnce(testContext)
            assertEquals(Engine.DohSettingsMode.OFF, settings.getDohSettingsMode())
            assertTrue(DejavuDefaults.takeDnsNotice(testContext))
            assertFalse(DejavuDefaults.takeDnsNotice(testContext))

            settings.setDohSettingsMode(Engine.DohSettingsMode.MAX)
            DejavuDefaults.applyOnce(testContext)
            assertEquals(Engine.DohSettingsMode.MAX, settings.getDohSettingsMode())
            assertFalse(DejavuDefaults.takeDnsNotice(testContext))
        }
    }

    @Test
    fun `remote debugging is off again at every start, and so is its switch`() {
        val key = testContext.getString(R.string.pref_key_remote_debugging)
        val switchPreferences = PreferenceManager.getDefaultSharedPreferences(testContext)
        settings.preferences.edit { putBoolean(key, true) }
        switchPreferences.edit { putBoolean(key, true) }
        assertTrue(settings.isRemoteDebuggingEnabled)

        DejavuDefaults.applyEveryStart(testContext)

        assertFalse(settings.isRemoteDebuggingEnabled)
        assertFalse(switchPreferences.getBoolean(key, true))
    }

    @Test
    fun `Startpage added by Dejavu searches the whole web, while GitHub and the user's own engines search one site`() {
        val startpage = engine("https://www.startpage.com/sp/search?query={searchTerms}")
        val github = engine("https://github.com/search?q={searchTerms}")
        val bundled = engine("https://www.startpage.com/sp/search?query={searchTerms}", SearchEngine.Type.BUNDLED)

        assertTrue(DejavuDefaults.isAddedWebSearch(startpage))
        assertFalse(DejavuDefaults.isAddedWebSearch(github))
        assertFalse(DejavuDefaults.isAddedWebSearch(bundled))
    }

    private fun engine(url: String, type: SearchEngine.Type = SearchEngine.Type.CUSTOM) = SearchEngine(
        id = url,
        name = url,
        icon = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
        type = type,
        resultUrls = listOf(url),
    )
}
