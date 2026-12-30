/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.SwitchPreferenceCompat
import io.mockk.every
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.helpers.FenixGleanTestRule
import org.mozilla.fenix.settings.RadioButtonPreference
import org.mozilla.fenix.settings.TabsSettingsFragment
import org.mozilla.fenix.settings.requirePreference
import org.mozilla.fenix.utils.Settings
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ArchiveTabsSettingTest {
    @get:Rule val gleanRule = FenixGleanTestRule(testContext)

    @Test
    fun `archiving is available only for automatic closing and remembers the choice`() {
        val settings = Settings(testContext)
        every { testContext.components.settings } returns settings
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        val fragment = TabsSettingsFragment().apply { arguments = Bundle() }
        activity.supportFragmentManager.beginTransaction().add(fragment, "auto-close").commitNow()
        val archive = fragment.requirePreference<SwitchPreferenceCompat>(R.string.pref_key_dejavu_archive_tabs)
        val manual = fragment.requirePreference<RadioButtonPreference>(R.string.pref_key_close_tabs_manually)

        assertFalse(archive.isChecked)
        assertFalse(archive.isEnabled)
        assertTrue(archive.summary.toString().contains(testContext.getString(R.string.dejavu_archived_tabs)))
        manual.updateRadioValue(false)
        assertTrue(archive.isEnabled)
        archive.performClick()
        assertTrue(Settings(testContext).archiveAutoClosedTabs)
        manual.updateRadioValue(true)
        assertFalse(archive.isEnabled)
        assertTrue(archive.isChecked)
    }
}
