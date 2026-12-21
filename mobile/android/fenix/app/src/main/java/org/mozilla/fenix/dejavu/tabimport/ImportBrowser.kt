/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import java.text.Collator
import mozilla.components.support.utils.Browsers
import mozilla.components.support.utils.ext.packageManagerCompatHelper

internal class ImportBrowser(
    val packageName: String,
    val name: String,
    val launchIntent: Intent,
    val pickerIntent: Intent?,
)

internal fun importBrowsers(context: Context): List<ImportBrowser> {
    val manager = context.packageManager
    val browserIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
    val declared = context.packageManagerCompatHelper.queryIntentActivitiesCompat(browserIntent, 0)
        .map { it.activityInfo }
    val browsers = declared + Browsers.all(context).installedBrowsers
    return browserApps(browsers, context.packageName).mapNotNull { app ->
        val launch = manager.getLaunchIntentForPackage(app.packageName) ?: return@mapNotNull null
        val name = app.loadLabel(manager).toString().trim().ifEmpty { app.packageName }
        ImportBrowser(app.packageName, name, launch, context.linkPicker(app.packageName))
    }.sortedWith(compareBy(Collator.getInstance()) { it.name })
}

internal fun browserApps(activities: List<ActivityInfo>, ownPackage: String): List<ApplicationInfo> =
    activities.asSequence()
        .filter { it.exported && it.enabled }
        .map { it.applicationInfo }
        .filter { it.packageName != ownPackage && it.enabled && it.flags and ApplicationInfo.FLAG_SUSPENDED == 0 }
        .distinctBy { it.packageName }
        .toList()

private fun Context.linkPicker(browser: String): Intent? =
    listOf(Intent.ACTION_GET_CONTENT, Intent.ACTION_PICK).firstNotNullOfOrNull { action ->
        val intent = Intent(action).setPackage(browser).setType("text/uri-list")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        val activity = packageManagerCompatHelper.resolveActivityCompat(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo
        intent.takeIf { activity != null && activity.exported && activity.packageName == browser }
    }
