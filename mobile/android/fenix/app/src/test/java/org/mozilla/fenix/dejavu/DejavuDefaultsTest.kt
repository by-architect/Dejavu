/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu

import android.graphics.Bitmap
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.mockk.every
import mozilla.components.browser.state.search.SearchEngine
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R
import org.mozilla.fenix.ext.components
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
