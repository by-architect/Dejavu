/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialog
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.ext.components

@Composable
internal fun AiBackupDialog(onClose: () -> Unit, onRestored: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val organizer = remember { AiOrganizer(app) }
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<AiHistory.Entry>>(emptyList()) }
    var selected by remember { mutableStateOf<AiHistory.Entry?>(null) }
    var details by remember { mutableStateOf<AiRecord?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val entry = selected
    val record = details
    LaunchedEffect(Unit) { entries = organizer.entries() }

    fun back() {
        if (busy) return
        if (deleting) {
            deleting = false
        } else if (selected == null) onClose() else {
            selected = null
            details = null
        }
    }
    fun title(file: AiHistory.Entry): String {
        val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR
        return app.getString(R.string.dejavu_ai_backup_date, DateUtils.formatDateTime(app, file.time, flags))
    }

    DejavuDialog(
        title = entry?.let(::title) ?: stringResource(R.string.dejavu_ai_backups),
        icon = R.drawable.mozac_ic_sparkle_24,
        onDismissRequest = ::back,
        buttons = {
            DejavuDialogButton(stringResource(R.string.dejavu_back), ::back, enabled = !busy)
            if (entry != null && deleting) {
                DejavuDialogButton(
                    text = stringResource(R.string.dejavu_delete),
                    style = DejavuButtonStyle.Danger,
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                if (organizer.delete(entry)) {
                                    entries = organizer.entries()
                                    selected = null
                                    details = null
                                } else {
                                    Toast.makeText(app, R.string.dejavu_ai_delete_failed, Toast.LENGTH_LONG).show()
                                }
                            } finally {
                                deleting = false
                                busy = false
                            }
                        }
                    },
                )
            } else if (entry != null && record != null) {
                DejavuDialogButton(
                    text = stringResource(R.string.dejavu_ai_restore),
                    style = DejavuButtonStyle.Primary,
                    enabled = !busy,
                    onClick = {
                        busy = true
                        app.components.applicationScope.launch {
                            val success = try {
                                organizer.restore(entry)
                                true
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                false
                            }
                            withContext(Dispatchers.Main) {
                                busy = false
                                val text = if (success) R.string.dejavu_backup_restored else R.string.dejavu_backup_restore_failed
                                Toast.makeText(app, text, Toast.LENGTH_LONG).show()
                                if (success) onRestored()
                            }
                        }
                    },
                )
            }
        },
    ) {
        if (deleting) {
            Text(stringResource(R.string.dejavu_ai_confirm_delete))
        } else if (entry == null || record == null) {
            Text(stringResource(if (entries.isEmpty()) R.string.dejavu_ai_empty else R.string.dejavu_ai_keep))
            for (file in entries) {
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                details = file.read()
                                selected = file
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                Toast.makeText(app, R.string.dejavu_ai_read_failed, Toast.LENGTH_LONG).show()
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(title(file)) }
            }
        } else {
            Text(stringResource(R.string.dejavu_ai_prompt), style = MaterialTheme.typography.titleSmall)
            Text(record.prompt, modifier = Modifier.padding(vertical = 8.dp))
            Text(
                stringResource(if (entry.completed) R.string.dejavu_ai_changes else R.string.dejavu_ai_incomplete),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(record.changes, modifier = Modifier.padding(vertical = 8.dp))
            Text(stringResource(R.string.dejavu_ai_restore_note), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { deleting = true }, enabled = !busy) {
                Text(stringResource(R.string.dejavu_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
