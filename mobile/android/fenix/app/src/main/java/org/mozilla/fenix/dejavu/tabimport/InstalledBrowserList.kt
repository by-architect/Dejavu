/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.compose.list.IconListItem
import org.mozilla.fenix.dejavu.settings.SettingsHint
import org.mozilla.fenix.dejavu.settings.settingsCard
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialog
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.ui.iconPainter

private class BrowserRow(val browser: ImportBrowser, val icon: ImageBitmap?)

private suspend fun browserRows(context: Context): List<BrowserRow> = withContext(Dispatchers.IO) {
    val size = (40.dp.value * context.resources.displayMetrics.density).roundToInt()
    val browsers = runCatching { importBrowsers(context) }.getOrDefault(emptyList())
    browsers.map { browser ->
        val icon = runCatching {
            context.packageManager.getApplicationIcon(browser.packageName).toBitmap(size, size).asImageBitmap()
        }.getOrNull()
        BrowserRow(browser, icon)
    }
}

@Composable
internal fun InstalledBrowserList(enabled: Boolean, onPicked: (Intent) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val rows by produceState<List<BrowserRow>?>(null, context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = browserRows(context)
        }
    }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.let(onPicked)
    }

    val apps = rows
    when {
        apps == null -> LinearProgressIndicator()
        apps.isEmpty() -> SettingsHint(stringResource(R.string.dejavu_browser_import_none))
        else -> apps.forEachIndexed { index, row ->
            val browser = row.browser
            IconListItem(
                label = browser.name,
                beforeIconPainter = row.icon?.let { BitmapPainter(it) }
                    ?: iconPainter(iconsR.drawable.mozac_ic_globe_24),
                beforeIconTint = Color.Unspecified,
                modifier = Modifier.settingsCard(index, apps.size),
                enabled = enabled,
                onClick = {
                    val intent = browser.pickerIntent
                    if (intent == null || !tryLaunch { picker.launch(intent) }) {
                        selected = browser.packageName
                    }
                },
            )
        }
    }
    apps?.firstOrNull { it.browser.packageName == selected }?.let { row ->
        ShareTabsDialog(row, onDismiss = { selected = null })
    }
}

@Composable
private fun ShareTabsDialog(row: BrowserRow, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val browser = row.browser
    DejavuDialog(
        title = stringResource(R.string.dejavu_browser_import_from, browser.name),
        iconImage = row.icon,
        onDismissRequest = onDismiss,
        buttons = {
            DejavuDialogButton(stringResource(R.string.dejavu_cancel), onDismiss)
            DejavuDialogButton(
                text = stringResource(R.string.dejavu_browser_import_open, browser.name),
                style = DejavuButtonStyle.Primary,
                onClick = {
                    onDismiss()
                    if (!tryLaunch { context.startActivity(browser.launchIntent) }) {
                        Toast.makeText(context, R.string.dejavu_browser_import_unavailable, Toast.LENGTH_LONG).show()
                    }
                },
            )
        },
    ) {
        val steps = when (browser.packageName) {
            "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
            "com.brave.browser", "com.brave.browser_beta", "com.brave.browser_nightly",
            -> R.string.dejavu_browser_import_chromium
            "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.fennec_fdroid",
            -> R.string.dejavu_browser_import_firefox
            else -> R.string.dejavu_browser_import_other
        }
        Text(stringResource(steps, stringResource(R.string.dejavu_browser_import_share)))
    }
}

private fun tryLaunch(launch: () -> Unit): Boolean = try {
    launch()
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
