/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.InputStream
import java.lang.ref.WeakReference
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.compose.base.utils.toLocaleString
import mozilla.components.support.base.log.logger.Logger
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.compose.list.IconListItem
import org.mozilla.fenix.compose.list.SwitchListItem
import org.mozilla.fenix.compose.list.TextListItem
import org.mozilla.fenix.dejavu.ai.AiBackupDialog
import org.mozilla.fenix.dejavu.discover.NewThing
import org.mozilla.fenix.dejavu.discover.rememberNewUntilExit
import org.mozilla.fenix.dejavu.settings.DejavuAppIcon
import org.mozilla.fenix.dejavu.settings.DejavuComposeFragment
import org.mozilla.fenix.dejavu.settings.SettingsHeader
import org.mozilla.fenix.dejavu.settings.SettingsHint
import org.mozilla.fenix.dejavu.settings.appIconChangeMessage
import org.mozilla.fenix.dejavu.settings.dejavuSettings
import org.mozilla.fenix.dejavu.settings.settingsCard
import org.mozilla.fenix.dejavu.sync.DejavuSync
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialog
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.ui.iconPainter
import org.mozilla.fenix.ext.components

/**
 * Backs Dejavu up, by itself after every change and to a file, restores it, and brings the workspaces of Zen's newest
 * backup in, see [AutoBackup], [DejavuBackups] and [ZenImporter]. Saving, restoring and bringing in carry on when the
 * screen closes meanwhile; restoring ends with Dejavu starting again.
 */
class DejavuBackupFragment : DejavuComposeFragment(R.string.dejavu_settings_backup) {
    @Suppress("LongMethod", "CognitiveComplexMethod")
    @Composable
    override fun DejavuScreen() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val settings = remember { dejavuSettings() }
        val customActions by settings.customActions.collectAsState()
        val syncStatus by DejavuSync.status.collectAsState()
        val auto by AutoBackup.status.collectAsState()
        var busy by remember { mutableStateOf(false) }
        var aiBackups by remember { mutableStateOf(false) }
        var confirmingBackup by remember { mutableStateOf(false) }
        var choosingKeep by remember { mutableStateOf(false) }
        var restoring by remember { mutableStateOf<PendingRestore?>(null) }
        var importing by remember { mutableStateOf<PendingImport?>(null) }
        var saved by remember { mutableStateOf<List<BackupFile>?>(null) }
        var folderLabel by remember { mutableStateOf<String?>(null) }
        var zenFolder by remember { mutableStateOf<Uri?>(null) }
        var zenFolderLabel by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(auto.lastAt, auto.folder, auto.keep) {
            withContext(Dispatchers.IO) { AutoBackup.refreshStatus(context) }
            saved = AutoBackup.list(context)
            folderLabel = withContext(Dispatchers.IO) {
                (AutoBackup.folder(context) as? BackupFolder.Picked)?.label()
            }
        }
        LaunchedEffect(Unit) {
            zenFolder = withContext(Dispatchers.IO) { ZenBackupFolder.get(context) }
        }
        LaunchedEffect(zenFolder) {
            zenFolderLabel = zenFolder?.let { folder ->
                withContext(Dispatchers.IO) { BackupFolder.Picked(context, folder).label() }
            }
        }

        val createFile = remember { ActivityResultContracts.CreateDocument(BackupZip.MIME_TYPE) }
        val saver = rememberLauncherForActivityResult(createFile) { uri ->
            if (uri != null) {
                busy = true
                context.runInApp(onEnd = { busy = false }, failed = R.string.dejavu_backup_save_failed) { app ->
                    val written = DejavuBackups(app).write(uri)
                    if (written) R.string.dejavu_backup_saved else R.string.dejavu_backup_save_failed
                }
            }
        }
        val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                busy = true
                scope.launch {
                    val resolver = context.applicationContext.contentResolver
                    val open = { checkNotNull(resolver.openInputStream(uri)) }
                    restoring = read(context, open)
                    busy = false
                }
            }
        }
        val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) AutoBackup.setFolder(context, uri)
        }
        val readZen: (Uri) -> Unit = { folder ->
            busy = true
            scope.launch {
                importing = readZenFolder(context, folder)
                zenFolder = withContext(Dispatchers.IO) { ZenBackupFolder.get(context) }
                busy = false
            }
        }
        val zenPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) readZen(uri)
        }
        val backUp = { launchSafely { saver.launch(BackupZip.name(System.currentTimeMillis())) } }

        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingsHint(stringResource(R.string.dejavu_backup_hint_all))

            val backupNew = rememberNewUntilExit(NewThing.BACKUP)
            SettingsHeader(stringResource(R.string.dejavu_backup_auto_header), isNew = backupNew)
            SwitchListItem(
                label = stringResource(R.string.dejavu_backup_auto),
                description = stringResource(R.string.dejavu_backup_auto_summary),
                maxLabelLines = Int.MAX_VALUE,
                maxDescriptionLines = Int.MAX_VALUE,
                checked = auto.enabled,
                showSwitchAfter = true,
                modifier = Modifier.settingsCard(index = 0, count = 4),
                onClick = { AutoBackup.setEnabled(context, it) },
            )
            TextListItem(
                label = stringResource(R.string.dejavu_backup_folder),
                description = if (auto.folder == null) {
                    stringResource(R.string.dejavu_backup_folder_internal)
                } else {
                    folderLabel ?: auto.folder?.lastPathSegment.orEmpty()
                },
                maxDescriptionLines = Int.MAX_VALUE,
                modifier = Modifier.settingsCard(index = 1, count = 4),
                onClick = { launchSafely { folderPicker.launch(auto.folder) } },
            )
            TextListItem(
                label = stringResource(R.string.dejavu_backup_keep),
                description = auto.keep.toLocaleString(),
                modifier = Modifier.settingsCard(index = 2, count = 4),
                onClick = { choosingKeep = true },
            )
            IconListItem(
                label = stringResource(R.string.dejavu_backup_now),
                description = lastBackupText(context, auto),
                maxDescriptionLines = Int.MAX_VALUE,
                beforeIconPainter = iconPainter(iconsR.drawable.mozac_ic_sync_24),
                enabled = !busy && !auto.running,
                modifier = Modifier.settingsCard(index = 3, count = 4),
                onClick = {
                    scope.launch {
                        val written = AutoBackup.backUpNow(context)
                        if (!written) toast(context, R.string.dejavu_backup_save_failed)
                        saved = AutoBackup.list(context)
                    }
                },
            )
            if (auto.folder != null) {
                TextListItem(
                    label = stringResource(R.string.dejavu_backup_folder_internal_button),
                    modifier = Modifier.padding(top = 8.dp).settingsCard(index = 0, count = 1),
                    onClick = { AutoBackup.setFolder(context, null) },
                )
            }

            TextListItem(
                label = stringResource(R.string.dejavu_ai_backups),
                description = stringResource(R.string.dejavu_ai_keep),
                maxDescriptionLines = Int.MAX_VALUE,
                enabled = !busy,
                modifier = Modifier.padding(top = 8.dp).settingsCard(index = 0, count = 1),
                onClick = { aiBackups = true },
            )

            saved?.takeIf { it.isNotEmpty() }?.let { files ->
                SettingsHeader(stringResource(R.string.dejavu_backup_saved_list))
                files.forEachIndexed { index, file ->
                    SavedBackupRow(
                        file = file,
                        enabled = !busy,
                        modifier = Modifier.settingsCard(index = index, count = files.size),
                        onRestore = {
                            busy = true
                            scope.launch {
                                restoring = read(context, file.open)
                                busy = false
                            }
                        },
                        onPin = {
                            scope.launch {
                                if (!AutoBackup.setPinned(file, !file.pinned)) {
                                    toast(context, R.string.dejavu_backup_pin_failed)
                                }
                                saved = AutoBackup.list(context)
                            }
                        },
                    )
                }
                SettingsHint(stringResource(R.string.dejavu_backup_pin_hint))
            }

            SettingsHeader(stringResource(R.string.dejavu_backup_file_header), isNew = backupNew)
            IconListItem(
                label = stringResource(R.string.dejavu_backup_save),
                beforeIconPainter = iconPainter(iconsR.drawable.mozac_ic_save_file_24),
                enabled = !busy,
                modifier = Modifier.settingsCard(index = 0, count = 2),
                onClick = { if (customActions.isEmpty()) backUp() else confirmingBackup = true },
            )
            IconListItem(
                label = stringResource(R.string.dejavu_backup_restore),
                beforeIconPainter = iconPainter(iconsR.drawable.mozac_ic_arrow_counter_clockwise_24),
                enabled = !busy,
                modifier = Modifier.settingsCard(index = 1, count = 2),
                onClick = { launchSafely { opener.launch(BackupZip.OPEN_TYPES) } },
            )
            SettingsHint(stringResource(R.string.dejavu_backup_private_note))

            SettingsHeader(stringResource(R.string.dejavu_sync_source_zen), isNew = backupNew)
            ZenSection(
                folder = zenFolder,
                folderLabel = zenFolderLabel,
                enabled = !busy,
                onRestore = {
                    val folder = zenFolder
                    if (folder != null) readZen(folder) else launchSafely { zenPicker.launch(null) }
                },
                onPickFolder = { launchSafely { zenPicker.launch(zenFolder) } },
            )
            if (busy || auto.running) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
        }

        if (aiBackups) {
            AiBackupDialog(onClose = { aiBackups = false }, onRestored = { aiBackups = false })
        }
        if (confirmingBackup) {
            PrivateBackupDialog(
                onBackUp = {
                    confirmingBackup = false
                    backUp()
                },
                onDismiss = { confirmingBackup = false },
            )
        }
        if (choosingKeep) {
            KeepDialog(
                keep = auto.keep,
                onPick = { keep ->
                    choosingKeep = false
                    AutoBackup.setKeep(context, keep)
                },
                onDismiss = { choosingKeep = false },
            )
        }
        restoring?.let { pending ->
            RestoreDialog(
                backup = pending.backup,
                syncsZen = syncStatus.syncsZen,
                onRestore = { installExtensions, icon ->
                    restoring = null
                    busy = true
                    val host = WeakReference(activity)
                    context.runInApp(onEnd = { busy = false }, failed = R.string.dejavu_backup_restore_failed) { app ->
                        DejavuBackups(app).restore(pending.open, pending.backup, installExtensions)
                        if (icon != null && !withContext(Dispatchers.Main) { restoreAppIcon(host.get(), icon) }) {
                            withContext(Dispatchers.IO) { AutoBackup.restored(app, complete = false) }
                        }
                        withContext(Dispatchers.Main) { DejavuBackups.restart(app) }
                        null
                    }
                },
                onDismiss = { restoring = null },
            )
        }
        importing?.let { pending ->
            ZenDialog(
                summary = pending.summary,
                createdAt = pending.createdAt,
                syncsZen = syncStatus.syncsZen,
                onImport = { includeUnpinned, replace ->
                    importing = null
                    busy = true
                    context.runInApp(onEnd = { busy = false }, failed = R.string.dejavu_backup_zen_failed) { app ->
                        ZenImporter(app).import(pending.profile, includeUnpinned, replace)
                        R.string.dejavu_backup_zen_restored
                    }
                },
                onDismiss = { importing = null },
            )
        }
    }
}

/** A backup read from the file [open] opens, waiting for the user to restore it. */
private class PendingRestore(val open: () -> InputStream, val backup: DejavuBackup)

internal fun DejavuBackup.iconToOffer(context: Context): DejavuAppIcon? = runCatching {
    appIcon?.takeIf {
        it in DejavuAppIcon.choices && it != DejavuAppIcon.current(context) && it.drawable(context) != null
    }
}.getOrNull()

internal fun restoreAppIcon(activity: Activity?, icon: DejavuAppIcon): Boolean {
    if (activity == null || activity.isFinishing || activity.isDestroyed) return false
    if (icon !in DejavuAppIcon.choices) return false
    return runCatching {
        val current = DejavuAppIcon.current(activity)
        current == icon || (icon.drawable(activity) != null && DejavuAppIcon.change(activity, current, icon))
    }.onFailure { Logger.warn("Restoring the app icon failed", it) }.getOrDefault(false)
}

/**
 * The workspaces of Zen's newest backup, or of the files of a Zen profile, and what they bring, waiting for the user to
 * bring them in. [createdAt] is when the backup was made, or `null` when it does not say.
 */
private class PendingImport(val profile: ZenProfile, val summary: ZenImport.Summary, val createdAt: Long?)

/**
 * Reads Zen's backup folder [folder] and what bringing it in would bring, see [ZenImporter.readFolder], and keeps the
 * folder for next time when a backup of Zen was in it. Tells the user why there is nothing to bring in otherwise.
 */
private suspend fun readZenFolder(context: Context, folder: Uri): PendingImport? {
    val importer = ZenImporter(context)
    val read = importer.readFolder(folder)
    if (read is ZenFolderRead.Found || read is ZenFolderRead.Encrypted) {
        withContext(Dispatchers.IO) { ZenBackupFolder.set(context, folder) }
    }
    val message = when (read) {
        is ZenFolderRead.Found -> {
            val summary = importer.preview(read.profile)
            if (summary.workspaces > 0) return PendingImport(read.profile, summary, read.createdAt)
            R.string.dejavu_backup_zen_no_workspaces
        }
        ZenFolderRead.Encrypted -> R.string.dejavu_backup_zen_encrypted
        ZenFolderRead.Empty -> R.string.dejavu_backup_zen_no_backup
        ZenFolderRead.Gone -> {
            withContext(Dispatchers.IO) { if (ZenBackupFolder.get(context) == folder) ZenBackupFolder.forget(context) }
            R.string.dejavu_backup_zen_folder_gone
        }
    }
    toast(context, message)
    return null
}

/** Reads the backup [open] opens, or tells the user why it cannot be restored. */
private suspend fun read(context: Context, open: () -> InputStream): PendingRestore? =
    when (val read = DejavuBackups(context).read(open)) {
        is BackupRead.Found -> PendingRestore(open, read.backup)
        BackupRead.NotBackup -> null.also { toast(context, R.string.dejavu_backup_bad_file) }
        BackupRead.TooNew -> null.also { toast(context, R.string.dejavu_backup_too_new) }
    }

/** When [status]'s last backup was made, or why there is none. */
@Composable
private fun lastBackupText(context: Context, status: AutoBackup.Status): String = when {
    status.failed -> stringResource(R.string.dejavu_backup_failed)
    status.lastAt == 0L -> stringResource(R.string.dejavu_backup_none_yet)
    else -> stringResource(R.string.dejavu_backup_last, DateUtils.formatDateTime(context, status.lastAt, DATE_FLAGS))
}

/** A backup Dejavu made by itself, which [onRestore] restores, with its pin at the end, which [onPin] turns over. */
@Composable
private fun SavedBackupRow(
    file: BackupFile,
    enabled: Boolean,
    modifier: Modifier,
    onRestore: () -> Unit,
    onPin: () -> Unit,
) {
    val context = LocalContext.current
    TextListItem(
        label = DateUtils.formatDateTime(context, file.modifiedAtOrName(), DATE_FLAGS),
        description = listOfNotNull(
            stringResource(R.string.dejavu_backup_pinned).takeIf { file.pinned },
            stringResource(R.string.dejavu_backup_before_restore).takeIf { file.kind == BackupKind.BEFORE_RESTORE },
            Formatter.formatShortFileSize(context, file.size),
        ).joinToString(" · "),
        enabled = enabled,
        modifier = modifier,
        onClick = onRestore,
        iconPainter = iconPainter(
            if (file.pinned) iconsR.drawable.mozac_ic_pin_fill_24 else iconsR.drawable.mozac_ic_pin_24,
        ),
        iconDescription = stringResource(if (file.pinned) R.string.dejavu_backup_unpin else R.string.dejavu_backup_pin),
        iconTint = if (file.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        onIconClick = onPin,
    )
}

/** When the backup was made: the time in its name, or else when its file was written. */
private fun BackupFile.modifiedAtOrName(): Long {
    val time = Regex("(\\d{4})-(\\d{2})-(\\d{2})-(\\d{2})(\\d{2})(\\d{2})").find(name)?.groupValues ?: return modifiedAt
    return runCatching {
        Calendar.getInstance().apply {
            val (year, month, day, hour, minute) = time.drop(1).take(5).map { it.toInt() }
            set(year, month - 1, day, hour, minute, time[6].toInt())
        }.timeInMillis
    }.getOrDefault(modifiedAt)
}

/** Tells that a backup holds the custom actions with their tokens, before saving one. */
@Composable
private fun PrivateBackupDialog(onBackUp: () -> Unit, onDismiss: () -> Unit) {
    DejavuDialog(
        title = stringResource(R.string.dejavu_backup_save),
        onDismissRequest = onDismiss,
        icon = iconsR.drawable.mozac_ic_lock_24,
        buttons = {
            DejavuDialogButton(text = stringResource(R.string.dejavu_cancel), onClick = onDismiss)
            DejavuDialogButton(
                text = stringResource(R.string.dejavu_backup_save_button),
                onClick = onBackUp,
                style = DejavuButtonStyle.Primary,
            )
        },
    ) {
        Text(stringResource(R.string.dejavu_backup_private_confirm))
    }
}

/** Picks how many automatic backups stay in their folder. */
@Composable
private fun KeepDialog(keep: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    DejavuDialog(
        title = stringResource(R.string.dejavu_backup_keep),
        onDismissRequest = onDismiss,
        buttons = { DejavuDialogButton(text = stringResource(R.string.dejavu_cancel), onClick = onDismiss) },
    ) {
        AutoBackup.KEEP_CHOICES.forEach { choice ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected = choice == keep, role = Role.RadioButton, onClick = { onPick(choice) })
                    .padding(vertical = 4.dp),
            ) {
                RadioButton(selected = choice == keep, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(choice.toLocaleString(), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** What restoring [backup] brings back and replaces, for the user to confirm it. */
@Composable
private fun RestoreDialog(
    backup: DejavuBackup,
    syncsZen: Boolean,
    onRestore: (installExtensions: Boolean, icon: DejavuAppIcon?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val summary = remember(backup) { backup.summary }
    var installExtensions by remember(backup) { mutableStateOf(false) }
    val icon = remember(backup, context) { backup.iconToOffer(context) }
    var changeIcon by remember(backup, icon) { mutableStateOf(false) }
    val date = remember(backup) { DateUtils.formatDateTime(context, backup.createdAt, DATE_FLAGS) }
    DejavuDialog(
        title = stringResource(R.string.dejavu_backup_restore),
        onDismissRequest = onDismiss,
        icon = iconsR.drawable.mozac_ic_arrow_counter_clockwise_24,
        buttons = {
            DejavuDialogButton(text = stringResource(R.string.dejavu_cancel), onClick = onDismiss)
            DejavuDialogButton(
                text = stringResource(R.string.dejavu_backup_restore_button),
                onClick = { onRestore(installExtensions, icon.takeIf { changeIcon }) },
                style = DejavuButtonStyle.Primary,
            )
        },
    ) {
        Text(stringResource(R.string.dejavu_backup_from, date), modifier = Modifier.padding(bottom = 8.dp))
        CountRows(
            listOf(
                R.string.dejavu_backup_workspaces to summary.workspaces,
                R.string.dejavu_settings_pinned_tabs to summary.pinnedTabs,
                R.string.dejavu_sidebery_essentials to summary.essentials,
                R.string.dejavu_settings_folders to summary.folders,
                R.string.dejavu_settings_containers to summary.containers,
                R.string.dejavu_backup_open_tabs to summary.tabs,
                R.string.settings_title to summary.settings,
                R.string.dejavu_custom_actions to summary.customActions,
                R.string.dejavu_backup_about_config to summary.geckoPrefs,
                R.string.preferences_delete_browsing_data_site_permissions to summary.sitePermissions,
                R.string.preferences_search_engines to summary.searchEngines,
            ),
        )
        if (summary.extensions > 0) {
            RestoreSwitch(
                label = stringResource(R.string.dejavu_extensions) + " (" + summary.extensions.toLocaleString() + ")",
                description = stringResource(R.string.dejavu_backup_restore_extensions),
                checked = installExtensions,
                onChange = { installExtensions = it },
            )
        }
        if (icon != null) {
            RestoreSwitch(
                label = stringResource(R.string.dejavu_settings_app_icon) + " (" + stringResource(icon.label) + ")",
                description = appIconChangeMessage(),
                checked = changeIcon,
                onChange = { changeIcon = it },
            )
        }
        Note(stringResource(R.string.dejavu_backup_restore_replaces_all))
        if (syncsZen) Note(stringResource(R.string.dejavu_backup_sync_note))
        Note(stringResource(R.string.dejavu_backup_restart_note))
    }
}

/**
 * Restoring from Zen: from the newest backup in Zen's backup folder once the user picked it, see [ZenBackupFolder],
 * with the folder below it to pick another one.
 */
@Composable
private fun ZenSection(
    folder: Uri?,
    folderLabel: String?,
    enabled: Boolean,
    onRestore: () -> Unit,
    onPickFolder: () -> Unit,
) {
    val rows = if (folder != null) 2 else 1
    IconListItem(
        label = stringResource(R.string.dejavu_backup_zen_restore),
        description = folderLabel?.let { stringResource(R.string.dejavu_backup_zen_from_folder, it) },
        maxDescriptionLines = Int.MAX_VALUE,
        beforeIconPainter = iconPainter(iconsR.drawable.mozac_ic_import_data_24),
        enabled = enabled,
        modifier = Modifier.settingsCard(index = 0, count = rows),
        onClick = onRestore,
    )
    if (folder != null) {
        TextListItem(
            label = stringResource(R.string.dejavu_backup_zen_folder),
            description = folderLabel ?: folder.lastPathSegment.orEmpty(),
            maxDescriptionLines = Int.MAX_VALUE,
            enabled = enabled,
            modifier = Modifier.settingsCard(index = 1, count = rows),
            onClick = onPickFolder,
        )
    }
    SettingsHint(stringResource(R.string.dejavu_backup_zen_folder_hint))
}

/**
 * What restoring from Zen brings, for the user to add it next to the workspaces here or to put it in their place, with
 * Zen's unpinned tabs or without them. [createdAt] is when the backup was made, if it says.
 */
@Composable
private fun ZenDialog(
    summary: ZenImport.Summary,
    createdAt: Long?,
    syncsZen: Boolean,
    onImport: (includeUnpinned: Boolean, replace: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var unpinned by remember { mutableStateOf(false) }
    DejavuDialog(
        title = stringResource(R.string.dejavu_backup_zen_restore),
        onDismissRequest = onDismiss,
        icon = iconsR.drawable.mozac_ic_import_data_24,
        buttons = {
            DejavuDialogButton(text = stringResource(R.string.dejavu_cancel), onClick = onDismiss)
            DejavuDialogButton(
                text = stringResource(R.string.dejavu_backup_zen_replace),
                onClick = { onImport(unpinned, true) },
            )
            DejavuDialogButton(
                text = stringResource(R.string.dejavu_backup_zen_add),
                onClick = { onImport(unpinned, false) },
                style = DejavuButtonStyle.Primary,
            )
        },
    ) {
        createdAt?.let { time ->
            val date = remember(time) { DateUtils.formatDateTime(context, time, DATE_FLAGS) }
            Text(stringResource(R.string.dejavu_backup_from, date), modifier = Modifier.padding(bottom = 8.dp))
        }
        CountRows(
            listOf(
                R.string.dejavu_backup_workspaces to summary.workspaces,
                R.string.dejavu_settings_pinned_tabs to summary.pinnedTabs,
                R.string.dejavu_sidebery_essentials to summary.essentials,
                R.string.dejavu_settings_folders to summary.folders,
                R.string.dejavu_settings_containers to summary.containers,
            ),
        )
        if (summary.unpinnedTabs > 0) {
            RestoreSwitch(
                label = stringResource(R.string.dejavu_backup_zen_unpinned),
                description = stringResource(R.string.dejavu_backup_zen_unpinned_count, summary.unpinnedTabs),
                checked = unpinned,
                onChange = { unpinned = it },
            )
        }
        Note(stringResource(R.string.dejavu_backup_zen_choice))
        if (summary.leftOutContainers > 0) Note(stringResource(R.string.dejavu_backup_zen_containers_left_out))
        if (syncsZen) Note(stringResource(R.string.dejavu_backup_sync_note))
    }
}

/** Optional items on the restore confirmation. */
@Composable
private fun RestoreSwitch(label: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A row for each kind of item there is some of: its label, a string, and how many there are. */
@Composable
private fun CountRows(counts: List<Pair<Int, Int>>) {
    counts.filter { (_, count) -> count > 0 }.forEach { (label, count) ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        ) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(count.toLocaleString(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** A line of smaller text below the rows of a dialog. */
@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/**
 * Runs [work] in the app's scope rather than the screen's, so closing the screen does not cut it short, then shows the
 * message [work] gives, if any, or [failed] when it fails, and calls [onEnd].
 */
private fun Context.runInApp(onEnd: () -> Unit, @StringRes failed: Int, work: suspend (Context) -> Int?) {
    val app = applicationContext
    app.components.applicationScope.launch {
        val message = runCatching { work(app) }.getOrElse { error ->
            Logger.warn("Backing up or restoring failed", error)
            failed
        }
        withContext(Dispatchers.Main) {
            onEnd()
            message?.let { Toast.makeText(app, it, Toast.LENGTH_LONG).show() }
        }
    }
}

/** Runs [launch], which opens the system's file picker, unless the phone has none. */
private inline fun launchSafely(launch: () -> Unit) {
    try {
        launch()
    } catch (e: ActivityNotFoundException) {
        Logger.warn("No file picker to save to or open from", e)
    }
}

private fun toast(context: Context, @StringRes text: Int) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

private val DATE_FLAGS = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR
