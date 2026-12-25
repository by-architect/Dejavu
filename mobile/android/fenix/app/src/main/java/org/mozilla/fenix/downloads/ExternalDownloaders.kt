/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.downloads

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import java.text.Collator
import mozilla.components.feature.downloads.findDownloaders
import mozilla.components.feature.downloads.ui.DownloaderApp
import mozilla.components.support.utils.ext.packageManagerCompatHelper
import org.mozilla.fenix.R

internal class ExternalDownloaders(private val context: Context) {
    private val preferences = PreferenceManager.getDefaultSharedPreferences(context)
    private val appKey = context.getString(R.string.pref_key_external_downloader_app)

    fun isEnabled(): Boolean =
        preferences.getBoolean(context.getString(R.string.pref_key_external_download_manager), false)

    fun preferredApp(apps: List<DownloaderApp>): DownloaderApp? {
        val selected = preferences.getString(appKey, null)
        if (selected.isNullOrEmpty() || selected == context.packageName) return null
        val match = apps.firstOrNull { it.packageName == selected }
        if (match != null) return match

        // An installed downloader may not support this particular file.
        try {
            context.packageManagerCompatHelper.getApplicationInfoCompat(selected, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            preferences.edit { remove(appKey) }
        }
        return null
    }

    fun installedApps(): List<Pair<String, String>> =
        listOf("https", "http")
            .flatMap { findDownloaders(context, "$it://example.org/download", "application/octet-stream") }
            .filterNot { it.activityInfo.packageName == context.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { it.activityInfo.packageName to it.loadLabel(context.packageManager).toString() }
            .sortedWith(compareBy(Collator.getInstance()) { it.second })
}
