/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.downloads

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ResolveInfo
import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import androidx.preference.PreferenceManager
import mozilla.components.feature.downloads.ui.DownloaderApp
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R
import org.mozilla.fenix.downloads.dialog.createDownloadAppDialog
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class ExternalDownloadersTest {
    private val preferences = PreferenceManager.getDefaultSharedPreferences(testContext)
    private val key = testContext.getString(R.string.pref_key_external_downloader_app)
    private val downloaders = ExternalDownloaders(testContext)
    private val selected = downloader("test.selected")
    private val other = downloader("test.other")

    @Test
    fun `enabling external downloads still asks until an app is selected`() {
        assertFalse(downloaders.isEnabled())
        preferences.edit { putBoolean(testContext.getString(R.string.pref_key_external_download_manager), true) }
        assertTrue(downloaders.isEnabled())
        assertNull(downloaders.preferredApp(listOf(selected, other)))
    }

    @Test
    fun `cancelling the picker cancels the pending download`() {
        val controller = Robolectric.buildActivity(FragmentActivity::class.java)
        controller.get().setTheme(R.style.NormalTheme)
        var cancelled = false
        val dialog =
            createDownloadAppDialog(
                context = controller.setup().get(),
                downloaderApps = emptyList(),
                onAppSelected = { error("No app was chosen") },
                onCancel = { cancelled = true },
                onDismiss = {},
            )

        dialog.show()
        dialog.cancel()
        ShadowLooper.idleMainLooper()

        assertTrue(cancelled)
    }

    @Test
    fun `the saved package selects the matching app for this download until ask every time is chosen`() {
        preferences.edit { putString(key, selected.packageName) }
        val reopened = ExternalDownloaders(testContext)
        assertSame(selected, reopened.preferredApp(listOf(other, selected)))

        preferences.edit { putString(key, "") }
        assertNull(reopened.preferredApp(listOf(selected, other)))
    }

    @Test
    fun `an unsupported file keeps the installed downloader for the next download`() {
        register(selected.packageName, "Download")
        preferences.edit { putString(key, selected.packageName) }
        assertNull(downloaders.preferredApp(listOf(other)))
        assertSame(selected, downloaders.preferredApp(listOf(selected)))
    }

    @Test
    fun `a removed app resets the saved choice even when only the browser remains`() {
        preferences.edit { putString(key, selected.packageName) }
        assertNull(downloaders.preferredApp(listOf(downloader(testContext.packageName))))
        assertFalse(preferences.contains(key))
        assertNull(downloaders.preferredApp(listOf(selected, other)))
    }

    @Test
    fun `the picker lists each downloader once and excludes browsers and this app`() {
        register(selected.packageName, "Download")
        register(selected.packageName, "AnotherDownload")
        register(testContext.packageName, "Self")
        register("test.browser", "Browser")
        register("test.browser", "Browser", type = null)
        register("test.viewer", "Video", type = "video/*")

        assertEquals(listOf(selected.packageName), downloaders.installedApps().map { it.first })
    }

    private fun register(packageName: String, name: String, type: String? = "*/*") {
        val component = ComponentName(packageName, "$packageName.$name")
        val packages = shadowOf(testContext.packageManager)
        packages.addActivityIfNotPresent(component).exported = true
        packages.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("https")
                addDataScheme("http")
                type?.let { addDataType(it) }
            },
        )
    }

    private fun downloader(packageName: String) =
        DownloaderApp("Download", ResolveInfo(), packageName, "Download", "https://example.org/file", "text/plain")
}
