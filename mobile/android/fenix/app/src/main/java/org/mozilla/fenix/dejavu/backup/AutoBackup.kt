/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.FileObserver
import android.os.StrictMode
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mozilla.components.support.base.log.logger.Logger
import org.json.JSONObject
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.dejavu.workspaces.WorkspaceSerializer
import org.mozilla.fenix.ext.components

/**
 * Backs Dejavu up by itself whenever a setting changes, like Aegis backs up its vault after every change: a few seconds
 * after the last change, a new backup goes to the folder of automatic backups, see [BackupFolder], and only the newest
 * [Status.keep] stay there, besides the ones the user pinned. Every setting a backup holds counts, see [BackupStores],
 * with the custom actions, the prefs of about:config, the site permissions, the search engines, the containers, the
 * wallpapers and the workspaces with their pinned tabs. Opening and closing tabs alone does not, but a day after the
 * last backup the next start or change makes one anyway, with the tabs as they are then. Nothing is written when
 * nothing changed since the last backup, see [BackupJson.fingerprint].
 */
internal object AutoBackup {
    const val PREFS_NAME = "dejavu_backup"
    private const val KEY_ENABLED = "auto_enabled"
    private const val KEY_KEEP = "keep"
    private const val KEY_FOLDER = "folder"
    private const val KEY_LAST_AT = "last_at"
    private const val KEY_LAST_FILE = "last_file"
    private const val KEY_LAST_FINGERPRINT = "last_fingerprint"
    private const val KEY_FAILED = "failed"
    private const val KEY_RESTORED = "restored"

    const val DEFAULT_KEEP = 10
    val KEEP_CHOICES = listOf(3, 5, 10, 20, 50)

    // Changes come in bursts, like dragging a slider or setting up a workspace, so the backup waits for them to settle.
    @VisibleForTesting
    internal var settleMs = 10_000L
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val START_DELAY_MS = 15_000L

    private const val INTERNAL_FOLDER = "dejavu_backups"
    private const val SITE_PERMISSIONS_DATABASE = "site_permissions_database"
    private const val GECKO_PERMISSIONS = "permissions.sqlite"
    private const val SEARCH_ENGINES_FOLDER = "search-engines"

    // The preferences files of Dejavu whose own sections a backup holds, and the keys of them that are settings.
    private val SECTION_KEYS = mapOf(
        "kaizen_containers" to null,
        "dejavu_wallpapers" to null,
        "kaizen_sync" to setOf("enabled", "normal_tabs", "source"),
    )

    /**
     * How automatic backups are set, and how the last one went.
     *
     * @property enabled Whether Dejavu backs up by itself.
     * @property keep How many automatic backups stay in the folder.
     * @property folder The folder the user picked, or `null` for the one inside Dejavu.
     * @property lastAt When the last backup was made, in milliseconds, or 0 before the first.
     * @property lastFile The name of the last backup.
     * @property failed Whether the last try failed.
     * @property running Whether a backup is being made right now.
     */
    data class Status(
        val enabled: Boolean = true,
        val keep: Int = DEFAULT_KEEP,
        val folder: Uri? = null,
        val lastAt: Long = 0L,
        val lastFile: String? = null,
        val failed: Boolean = false,
        val running: Boolean = false,
    )

    private val logger = Logger("AutoBackup")
    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val mutex = Mutex()

    @Volatile
    private var paused = false

    @Volatile
    private var appContext: Context? = null

    // Kept here, as preferences and file observers forget listeners nothing else holds.
    private val listeners = mutableListOf<Pair<SharedPreferences, SharedPreferences.OnSharedPreferenceChangeListener>>()
    private val observers = mutableListOf<FileObserver>()
    private var lastGeckoPrefs: Map<String, Any>? = null

    /**
     * Starts backing up by itself in [scope], once Dejavu has started. Shows how a restore went when Dejavu restarted
     * after one.
     */
    fun start(context: Context, scope: CoroutineScope) {
        val app = context.applicationContext
        if (appContext != null) return
        appContext = app
        val started = System.currentTimeMillis()
        scope.launch(Dispatchers.IO) {
            clearInterruptedRestores(app.cacheDir, started)
            takeRestored(app)?.let { complete ->
                val message = if (complete) R.string.dejavu_backup_restored else R.string.dejavu_backup_restore_failed
                withContext(Dispatchers.Main) {
                    // Samsung's Toast looks for a file as it shows, while Dejavu is still starting.
                    app.components.strictMode.allowViolation(StrictMode::allowThreadDiskReads) {
                        Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                    }
                }
            }
            delay(START_DELAY_MS)
            refreshStatus(app)
            watchPreferences(app)
            watchFiles(app)
            watchCustomActions(app, scope)
            watchWorkspaces(app, scope)
            if (System.currentTimeMillis() - _status.value.lastAt >= DAY_MS) requestBackup()
        }
        scope.launch(Dispatchers.IO) {
            while (requests.receiveCatching().isSuccess) {
                delay(settleMs)
                // The changes made while waiting go into this backup too.
                var more = requests.tryReceive().isSuccess
                while (more) more = requests.tryReceive().isSuccess
                backupAttempt { backUp(app, BackupKind.AUTO, force = false) }
                    .onFailure { logger.warn("Backing up by itself failed", it) }
            }
        }
    }

    /** Asks for a backup once the changes settled, see [settleMs]. */
    fun requestBackup() {
        if (_status.value.enabled && !paused) requests.trySend(Unit)
    }

    /** Makes a backup now, even if nothing changed since the last one. Returns whether it was written. */
    suspend fun backUpNow(context: Context): Boolean = backUp(context.applicationContext, BackupKind.AUTO, force = true)

    /** Saves a recovery copy and pauses automatic backups until restart only if the copy succeeded. */
    suspend fun backUpBeforeRestore(context: Context): Boolean =
        backUp(context.applicationContext, BackupKind.BEFORE_RESTORE, force = true)

    suspend fun <T> withAiBackup(block: suspend () -> T): T = mutex.withLock {
        check(!paused)
        block()
    }

    fun resumeAfterFailedRestart() {
        paused = false
    }

    /** Remembers how a restore went, to tell once Dejavu started again. */
    fun restored(context: Context, complete: Boolean) {
        prefs(context).edit(commit = true) { putBoolean(KEY_RESTORED, complete) }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }
        _status.value = _status.value.copy(enabled = enabled)
        if (enabled) requestBackup()
    }

    fun setKeep(context: Context, keep: Int) {
        prefs(context).edit { putInt(KEY_KEEP, keep) }
        _status.value = _status.value.copy(keep = keep)
        appContext?.let { app ->
            CoroutineScope(Dispatchers.IO).launch {
                mutex.withLock {
                    if (!paused && _status.value.keep == keep) runCatching { prune(folder(app), keep) }
                }
            }
        }
    }

    /**
     * Sends automatic backups to [treeUri], a folder the user picked, or back to the folder inside Dejavu for `null`,
     * and makes one there right away.
     */
    fun setFolder(context: Context, treeUri: Uri?) {
        val resolver = context.contentResolver
        val old = _status.value.folder
        if (treeUri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { resolver.takePersistableUriPermission(treeUri, flags) }
        }
        // Zen's backup folder may be the same one, which still needs reading.
        if (old != null && old != treeUri && old != ZenBackupFolder.get(context)) {
            runCatching {
                resolver.releasePersistableUriPermission(
                    old,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        prefs(context).edit {
            if (treeUri != null) putString(KEY_FOLDER, treeUri.toString()) else remove(KEY_FOLDER)
            remove(KEY_LAST_FINGERPRINT)
        }
        _status.value = _status.value.copy(folder = treeUri)
        requestBackup()
    }

    /** The folder automatic backups go to now. */
    fun folder(context: Context): BackupFolder {
        val picked = prefs(context).getString(KEY_FOLDER, null)?.let(Uri::parse)
        return picked?.let { BackupFolder.Picked(context.applicationContext, it) } ?: internalFolder(context)
    }

    /** The automatic backups there are, newest first, the ones of the folder inside Dejavu too. */
    suspend fun list(context: Context): List<BackupFile> = withContext(Dispatchers.IO) {
        val picked = folder(context).takeIf { it is BackupFolder.Picked }
        val fromPicked = picked?.let { runCatching { it.list() }.getOrDefault(emptyList()) }.orEmpty()
        // A failed write in the picked folder can leave a partial file alongside its working internal fallback.
        (internalFolder(context).list() + fromPicked)
            .distinctBy { it.name }
            .sortedByDescending { it.name.filter(Char::isDigit) }
    }

    /** Reads how automatic backups are set, and how the last one went. */
    fun refreshStatus(context: Context) {
        val prefs = prefs(context)
        _status.value = _status.value.copy(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            keep = prefs.getInt(KEY_KEEP, DEFAULT_KEEP),
            folder = prefs.getString(KEY_FOLDER, null)?.let(Uri::parse),
            lastAt = prefs.getLong(KEY_LAST_AT, 0L),
            lastFile = prefs.getString(KEY_LAST_FILE, null),
            failed = prefs.getBoolean(KEY_FAILED, false),
        )
    }

    /**
     * Makes a backup of [kind] unless it would hold what the last one holds, see [BackupJson.fingerprint], and the last
     * one is less than a day old; [force] makes one anyway. A picked folder Dejavu can no longer write to gives way to
     * the one inside Dejavu, so a backup is still made, and the status tells it failed.
     */
    private suspend fun backUp(
        context: Context,
        kind: BackupKind,
        force: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (paused) return@withLock false
            if (!force && !prefs(context).getBoolean(KEY_ENABLED, true)) return@withLock false
            _status.value = _status.value.copy(running = true)
            try {
                val written = backupAttempt { backUpLocked(context, kind, force) }.getOrElse { error ->
                    logger.warn("Backing up failed", error)
                    prefs(context).edit { putBoolean(KEY_FAILED, true) }
                    false
                }
                if (written && kind == BackupKind.BEFORE_RESTORE) paused = true
                written
            } finally {
                refreshStatus(context)
                _status.value = _status.value.copy(running = false)
            }
        }
    }

    private suspend fun backUpLocked(context: Context, kind: BackupKind, force: Boolean): Boolean {
        val backups = DejavuBackups(context)
        val backup = backups.collect(kind)
        val fingerprint = BackupJson.fingerprint(BackupJson.toJson(backup))
        val prefs = prefs(context)
        val lastAt = prefs.getLong(KEY_LAST_AT, 0L)
        val unchanged = fingerprint == prefs.getString(KEY_LAST_FINGERPRINT, null)
        if (!force && unchanged && backup.createdAt - lastAt < DAY_MS) return true
        // The one the user asked for with Back up now is marked, so a later one in the same hour does not replace it.
        val made = BackupZip.name(backup.createdAt, kind)
        val asked = force && kind == BackupKind.AUTO
        val name = availableName(if (asked) made.removeSuffix(".zip") + ASKED_MARK + ".zip" else made, list(context))
        val wanted = folder(context)
        val saved = backupAttempt {
            wanted.write(name) { backups.write(it, backup) }
            wanted
        }.getOrElse { error ->
            if (wanted !is BackupFolder.Picked) throw error
            logger.warn("Saving in the chosen folder failed", error)
            internalFolder(context).also { folder -> folder.write(name) { backups.write(it, backup) } }
        }
        val failed = saved !== wanted || (wanted is BackupFolder.Picked && !wanted.isWritable)
        prefs.edit {
            putBoolean(KEY_FAILED, failed)
            putLong(KEY_LAST_AT, backup.createdAt)
            putString(KEY_LAST_FILE, name)
            putString(KEY_LAST_FINGERPRINT, fingerprint)
        }
        // A restore still needs to reopen its source archive, which may be the oldest unpinned backup.
        if (kind != BackupKind.BEFORE_RESTORE) {
            runCatching { prune(saved, prefs.getInt(KEY_KEEP, DEFAULT_KEEP)) }
        }
        return true
    }

    private fun availableName(name: String, files: List<BackupFile>): String {
        val taken = files.mapTo(mutableSetOf()) { BackupZip.pinnedName(it.name, pinned = false) }
        if (name !in taken) return name
        val base = name.removeSuffix(".zip")
        return generateSequence(1) { it + 1 }.map { "$base-$it.zip" }.first { it !in taken }
    }

    /**
     * Pins [file], or unpins it for `false`, see [BackupFile.pinned]: a pinned backup stays besides the newest
     * [Status.keep] ones. An unpinned one goes with the next backup once it is older than those. Returns whether it is
     * pinned or unpinned now.
     */
    suspend fun setPinned(file: BackupFile, pinned: Boolean): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            file.pinned == pinned || file.rename(BackupZip.pinnedName(file.name, pinned))
        }
    }

    /** Deletes the automatic backups of [folder] that [prunable] picks. */
    @VisibleForTesting
    internal fun prune(folder: BackupFolder, keep: Int) {
        prunable(folder.list(), keep).forEach { it.delete() }
    }

    /**
     * The backups of [files], newest first, that are not kept: an automatic backup made by itself in the same hour as
     * a newer one, which already holds its changes, so a burst of changes leaves one backup instead of pushing older
     * ones out, and then all but the newest [keep]. Pinned backups always stay, and one made with Back up now is not
     * replaced within its hour.
     */
    @VisibleForTesting
    internal fun prunable(files: List<BackupFile>, keep: Int): List<BackupFile> {
        val hours = mutableSetOf<String>()
        val (counted, sameHour) = files.filterNot { it.pinned }.partition { file ->
            val hour = HOUR_OF_AUTO_BACKUP.find(file.name)?.groupValues?.get(1)
            val asked = ASKED_NAME.containsMatchIn(file.name)
            hour == null || file.kind != BackupKind.AUTO || asked || hours.add(hour)
        }
        return sameHour + counted.drop(keep.coerceAtLeast(1))
    }

    // The hour an automatic backup was made in, from its name, see BackupZip.name.
    private val HOUR_OF_AUTO_BACKUP = Regex("^dejavu-auto-(\\d{4}-\\d{2}-\\d{2}-\\d{2})\\d{4}")

    // The end of the name of a backup made with Back up now, before ".zip", and of its other names: renamed when it
    // took the name of another one made the same second, see availableName, and pinned.
    private const val ASKED_MARK = "-now"
    private val ASKED_NAME = Regex("$ASKED_MARK(-\\d+)?(-pinned)?\\.zip$")

    private fun internalFolder(context: Context) = BackupFolder.Internal(File(context.filesDir, INTERNAL_FOLDER))

    // Through the app's context, which found the file on a background thread already, so the screens never look for it
    // on the main thread.
    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** How the restore Dejavu restarted after went, once: whether all of it came back, or `null` after no restore. */
    private fun takeRestored(context: Context): Boolean? {
        val prefs = prefs(context)
        if (!prefs.contains(KEY_RESTORED)) return null
        val complete = prefs.getBoolean(KEY_RESTORED, true) && !GeckoPrefs.hasPendingRestore(context)
        prefs.edit { remove(KEY_RESTORED) }
        return complete
    }

    /** Backs up after a setting of a preferences file a backup holds changed, unless the key belongs to this phone. */
    private fun watchPreferences(context: Context) {
        BackupStores.PREFS.forEach { store ->
            listen(store.preferences(context)) { key -> key == null || !store.isDeviceKey(key) }
        }
        SECTION_KEYS.forEach { (name, keys) ->
            listen(context.getSharedPreferences(name, Context.MODE_PRIVATE)) { key -> keys == null || key in keys }
        }
    }

    private fun listen(preferences: SharedPreferences, counts: (String?) -> Boolean) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (counts(key)) requestBackup()
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        listeners += preferences to listener
    }

    /**
     * Backs up after Gecko wrote a pref of about:config the user changed, or a site permission, and after the search
     * engines or the DataStore files of Firefox's settings changed. Gecko rewrites prefs.js for its own prefs too, so
     * the user's prefs are compared first.
     */
    @Suppress("DEPRECATION")
    private fun watchFiles(context: Context) {
        val written = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.DELETE or FileObserver.CREATE
        GeckoPrefs.profileDir(context)?.let { profile ->
            lastGeckoPrefs = GeckoPrefs.read(context)
            observers += object : FileObserver(profile.path, written or FileObserver.MODIFY) {
                override fun onEvent(event: Int, path: String?) {
                    when {
                        path == GeckoPrefs.PREFS_FILE && event and FileObserver.MODIFY == 0 -> {
                            val prefs = GeckoPrefs.read(context)
                            if (prefs != lastGeckoPrefs) {
                                lastGeckoPrefs = prefs
                                requestBackup()
                            }
                        }
                        path?.startsWith(GECKO_PERMISSIONS) == true -> requestBackup()
                        path == ExtensionBackup.DATABASE && event and FileObserver.MODIFY == 0 -> requestBackup()
                    }
                }
            }
        }
        context.getDatabasePath(SITE_PERMISSIONS_DATABASE).parentFile?.let { databases ->
            observers += object : FileObserver(databases.path, written or FileObserver.MODIFY) {
                override fun onEvent(event: Int, path: String?) {
                    if (path?.startsWith(SITE_PERMISSIONS_DATABASE) == true) requestBackup()
                }
            }
        }
        val dataStores = File(context.filesDir, BackupStores.DATA_STORE_FOLDER).apply { mkdirs() }
        observers += object : FileObserver(dataStores.path, written) {
            override fun onEvent(event: Int, path: String?) {
                if (path != null && BackupStores.isDataStoreBackedUp(path)) requestBackup()
            }
        }
        val engines = File(context.filesDir, SEARCH_ENGINES_FOLDER).apply { mkdirs() }
        observers += object : FileObserver(engines.path, written) {
            override fun onEvent(event: Int, path: String?) {
                requestBackup()
            }
        }
        observers.forEach { it.startWatching() }
    }

    private fun watchCustomActions(context: Context, scope: CoroutineScope) {
        scope.launch {
            DejavuSettings.get(context).customActions.drop(1).collect { requestBackup() }
        }
    }

    /** Backs up after the workspaces, their pinned tabs, folders or essentials changed, not after tabs alone. */
    private fun watchWorkspaces(context: Context, scope: CoroutineScope) {
        scope.launch {
            WorkspaceRepository.get(context).state
                .map { state ->
                    BackupJson.fingerprint(JSONObject().put("workspaces", JSONObject(WorkspaceSerializer.write(state))))
                }
                .distinctUntilChanged()
                .drop(1)
                .collect { requestBackup() }
        }
    }
}

private suspend fun <T> backupAttempt(block: suspend () -> T): Result<T> =
    runCatching { block() }.onFailure { error ->
        if (error !is Exception || error is CancellationException) throw error
    }

internal fun clearInterruptedRestores(cache: File, started: Long) {
    val restoreDirectory = Regex("(extension|wallpaper)-restore-[0-9a-f-]{36}")
    cache.listFiles().orEmpty().filter {
        restoreDirectory.matches(it.name) && it.isDirectory && it.lastModified() < started
    }.forEach { it.deleteRecursively() }
}
