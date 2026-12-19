/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.compose.list.IconListItem
import org.mozilla.fenix.dejavu.settings.settingsCard
import org.mozilla.fenix.dejavu.ui.iconPainter

@Composable
internal fun BrowserImportActions(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<List<BrowserLink>?>(null) }
    var reading by remember { mutableStateOf(false) }

    fun read(load: () -> List<BrowserLink>?) {
        reading = true
        scope.launch {
            val links = withContext(Dispatchers.IO) { runCatching(load).getOrNull() }
            reading = false
            if (links == null) {
                Toast.makeText(context, R.string.dejavu_browser_import_failed, Toast.LENGTH_LONG).show()
            } else {
                pending = links
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) read { context.contentResolver.openInputStream(uri)?.use(BrowserLinks::fromFile) }
    }
    Column(modifier) {
        InstalledBrowserList(enabled = !reading) { result ->
            read { result.pickedTabLinks(context.contentResolver::openInputStream) }
        }
        IconListItem(
            label = stringResource(R.string.dejavu_browser_import_paste),
            maxLabelLines = Int.MAX_VALUE,
            beforeIconPainter = iconPainter(R.drawable.dejavu_ic_clipboard_24),
            modifier = Modifier.settingsCard(index = 0, count = 2),
            enabled = !reading,
            onClick = {
                read {
                    val clip = runCatching { context.getSystemService(ClipboardManager::class.java)?.primaryClip }
                        .getOrNull()
                    BrowserLinks.fromText(clip.linksText())
                }
            },
        )
        IconListItem(
            label = stringResource(R.string.dejavu_browser_import_file),
            maxLabelLines = Int.MAX_VALUE,
            beforeIconPainter = iconPainter(iconsR.drawable.mozac_ic_import_data_24),
            modifier = Modifier.settingsCard(index = 1, count = 2),
            enabled = !reading,
            onClick = {
                try {
                    picker.launch(arrayOf("text/html", "text/plain", "text/uri-list", "application/octet-stream"))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.dejavu_browser_import_no_picker, Toast.LENGTH_LONG).show()
                }
            },
        )
        if (reading) LinearProgressIndicator()
    }

    pending?.let { links -> BrowserImportDialog(links, onDismiss = { pending = null }) }
}
