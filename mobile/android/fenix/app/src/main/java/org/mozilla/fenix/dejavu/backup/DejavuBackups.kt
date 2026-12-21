/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.normalTabs
import mozilla.components.browser.state.state.createTab
import mozilla.components.support.base.log.logger.Logger
import mozilla.components.support.utils.ext.packageManagerCompatHelper
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.containers.DejavuContainerStorage
import org.mozilla.fenix.dejavu.settings.DejavuAppIcon
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.sync.DejavuSync
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.dejavu.workspaces.WorkspaceWallpapers
import org.mozilla.fenix.ext.components

/**
 * Makes backups of Dejavu and restores them, see [DejavuBackup]: every setting of Dejavu and of Firefox, in preferences
 * and in DataStore files, the prefs of
 * about:config the user changed, what sites were allowed, the search engines added, the custom actions, the
 * workspaces with their tabs, the containers and the wallpapers. Files are read and written on [Dispatchers.IO], and
 * the workspaces change together with the tabs on the main thread.
 */
internal class DejavuBackups(context: Context) {
    private val appContext: Context = context.applicationContext
    private val logger = Logger("DejavuBackups")

    /** A backup of everything [DejavuBackup] holds, as it is now. */
    suspend fun collect(kind: BackupKind): DejavuBackup {
        val siteSettings = SiteSettingsBackup.collect(appContext)
        return withContext(Dispatchers.IO) {
            val storage = DejavuContainerStorage.get(appContext)
            storage.load()
            val state = WorkspaceRepository.get(appContext).state.value
            val own = state.workspaces.filter { it.device == null }.map { it.id }.toSet()
            // A temporary container is gone once its tabs close, so its tabs are left out.
            val tabs = appContext.components.core.store.state.normalTabs
                .filterNot { tab -> tab.contextId?.let(storage::isTemporary) == true }
                .map { tab ->
                    val url = tab.readerState.activeUrl ?: tab.content.url
                    BackupTab(tab.id, url, tab.content.title, tab.contextId, state.workspaceOf(tab.id))
                }
            val status = DejavuSync.status.value
            DejavuBackup(
                appVersion = versionName(),
                appIcon = DejavuAppIcon.current(appContext),
                createdAt = System.currentTimeMillis(),
                kind = kind,
                state = state,
                tabs = tabs,
                containers = storage.records.value.orEmpty()
                    .filterNot { it.temporary }
                    .map { BackupContainer(it.contextId, it.name, it.color, it.icon) },
                wallpapers = WorkspaceWallpapers.get(appContext).wallpapers.value.filterKeys(own::contains),
                settings = BackupStores.PREFS.associate { store ->
                    store.id to PrefsSnapshot.take(store, store.preferences(appContext))
                },
                customActions = DejavuSettings.get(appContext).customActions.value,
                sync = BackupSync(enabled = status.enabled, normalTabs = status.normalTabs, source = status.source),
                geckoPrefs = GeckoPrefs.read(appContext),
                siteSettings = siteSettings.takeUnless { it.isEmpty },
                searchEngines = searchEngineFiles(),
                dataStores = dataStoreFiles(),
                extensions = ExtensionBackup.collect(GeckoPrefs.profileDir(appContext)),
            )
        }
    }

    /** Writes [backup], with its wallpaper pictures and search engines, to [output]. */
    suspend fun write(output: OutputStream, backup: DejavuBackup) = withContext(Dispatchers.IO) {
        output.use {
            val wallpapers = WorkspaceWallpapers.get(appContext)
            val pictures = backup.wallpapers.values.map { it.file }.distinct().associateWith { name ->
                check(BackupZip.isPlainName(name))
                wallpapers.pictureFile(name).also { file -> check(file.isFile && file.length() > 0) }
            }
            val extensions = ExtensionBackup.files(GeckoPrefs.profileDir(appContext), backup.extensions)
            BackupZip.write(it, BackupJson.write(backup), pictures, backup.searchEngines.orEmpty(), extensions)
        }
    }

    /** Writes a backup of everything to [uri], a file the user picked. Returns whether it was written. */
    suspend fun write(uri: Uri): Boolean = runCatching {
        val backup = collect(BackupKind.MANUAL)
        val output = withContext(Dispatchers.IO) {
            checkNotNull(appContext.contentResolver.openOutputStream(uri, "wt"))
        }
        write(output, backup)
    }.onFailure { logger.warn("Saving a backup failed", it) }.isSuccess

    /** Reads the backup file at [uri]. */
    suspend fun read(uri: Uri): BackupRead = read { checkNotNull(appContext.contentResolver.openInputStream(uri)) }

    /** Reads the backup file [open] opens, once for its backup.json and once for its search engines. */
    suspend fun read(open: () -> InputStream): BackupRead = withContext(Dispatchers.IO) {
        val json = runCatching { open().use(BackupZip::readJson) }.getOrNull()
            ?: return@withContext BackupRead.NotBackup
        val engines = runCatching { open().use(BackupZip::readSearchEngines) }
            .getOrElse { return@withContext BackupRead.NotBackup }
        val defaultName = appContext.getString(R.string.dejavu_workspace_default_name)
        val result = BackupJson.read(json, defaultName, System.currentTimeMillis(), engines)
        if (result is BackupRead.Found && !BackupSettingsFiles.valid(result.backup)) BackupRead.NotBackup else result
    }

    /**
     * Restores [backup], read from the file [open] opens. A backup of how things are now is made first, see
     * [BackupKind.BEFORE_RESTORE], so the restore can be taken back. Its settings, custom actions and search engines
     * replace the ones here, as do its workspaces, the user's own, with its tabs opened again without loading them;
     * tabs open here stay open. Its containers join the ones here, its site permissions are added, and its wallpapers
     * come back, as does how workspaces sync. The prefs of about:config go in place when Dejavu starts again, see
     * [GeckoPrefs]: Dejavu has to restart after a restore, see [restart], which also puts every setting to work.
     *
     * @return Whether all of it came back.
     */
    suspend fun restore(open: () -> InputStream, backup: DejavuBackup, installExtensions: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            val extensions = if (installExtensions) backup.extensions else emptyList()
            val pictures = File(appContext.cacheDir, "wallpaper-restore-" + UUID.randomUUID())
            try {
                val names = backup.wallpapers.filterKeys(backup.ownWorkspaceIds::contains)
                    .values.map { it.file }.toSet()
                if (names.isNotEmpty()) {
                    check(pictures.mkdir())
                    open().use { input ->
                        BackupZip.readPictures(input, names) { name, picture ->
                            val file = File(pictures, name)
                            check(!file.exists() && BackupZip.copyTo(picture, file) && file.length() > 0)
                        }
                    }
                    check(names.all { BackupZip.isPlainName(it) && File(pictures, it).isFile })
                }
                ExtensionBackup.stage(appContext, open, extensions).use { packages ->
                    restorePrepared(backup, pictures, packages)
                }
            } finally {
                pictures.deleteRecursively()
            }
        }

    private suspend fun restorePrepared(
        backup: DejavuBackup,
        pictures: File,
        packages: ExtensionBackup.Packages,
    ): Boolean {
        check(AutoBackup.backUpBeforeRestore(appContext))
        val parts: List<Pair<String, suspend () -> Boolean>> = listOf(
            "extensions" to suspend { packages.install(appContext) },
            "containers" to suspend { restoreContainers(backup.containers) },
            "sync" to suspend { restoreSync(backup.sync) },
            "workspaces" to suspend {
                // Starting the next sync over deletes what sync kept, so it is off the main thread.
                withContext(Dispatchers.IO) {
                    DejavuSync.replacingWorkspaces { withContext(Dispatchers.Main) { restoreWorkspaces(backup) } }
                }
                true
            },
            "wallpapers" to suspend { restoreWallpapers(pictures, backup) },
            "settings" to suspend { restoreSettings(backup) },
            "settings files" to suspend {
                withContext(Dispatchers.IO) { BackupSettingsFiles.restore(appContext.filesDir, backup) }
            },
            "site settings" to suspend {
                backup.siteSettings?.let { SiteSettingsBackup.restore(appContext, it) } ?: true
            },
            "about:config" to suspend {
                backup.geckoPrefs?.let { withContext(Dispatchers.IO) { GeckoPrefs.restoreAtNextStart(appContext, it) } }
                true
            },
            "open tabs" to suspend {
                // The restart happens before the normal session autosave.
                val core = appContext.components.core
                core.sessionStorage.save(core.store.state)
            },
        )
        val complete = parts.map { (name, part) ->
            runCatching { part() }.onFailure { logger.warn("Restoring the $name failed", it) }.getOrDefault(false)
        }.all { it }
        AutoBackup.restored(appContext, complete)
        return complete
    }

    /** Adds the containers of a backup, or gives the ones with the same ids their names, colors and icons. */
    private suspend fun restoreContainers(containers: List<BackupContainer>): Boolean = withContext(Dispatchers.IO) {
        val storage = DejavuContainerStorage.get(appContext)
        storage.load()
        val existing = storage.records.value.orEmpty().associateBy { it.contextId }
        containers.forEach { container ->
            val record = existing[container.contextId]
            val same = record != null && record.name == container.name && record.color == container.color &&
                record.icon == container.icon
            if (!same) storage.saveContainer(container.contextId, container.name, container.color, container.icon)
        }
        true
    }

    /**
     * Puts the settings of [backup] in place of the ones here, apart from what belongs to this install, see
     * [PrefsStore.isDeviceKey], and its custom actions in place of the ones here.
     */
    private suspend fun restoreSettings(backup: DejavuBackup): Boolean = withContext(Dispatchers.IO) {
        BackupStores.PREFS.forEach { store ->
            backup.settings[store.id]?.let { values ->
                PrefsSnapshot.restore(store, store.preferences(appContext), values)
            }
        }
        backup.customActions?.let { DejavuSettings.get(appContext).replaceCustomActions(it) } ?: true
    }

    /**
     * Replaces the workspaces with those of [backup], and opens its tabs again without loading them, all at once on
     * the main thread, so nothing sees the workspaces without their tabs in between.
     */
    private fun restoreWorkspaces(backup: DejavuBackup) {
        val repository = WorkspaceRepository.get(appContext)
        val store = appContext.components.core.store
        val open = store.state.normalTabs.map { it.id }.toSet()
        val reopening = BackupRestore.tabsToOpen(backup, open)
        val reopened = reopening.associate { it.id to it.workspaceId }
        repository.update { current -> BackupRestore.restoredState(current, backup, open, reopened) to Unit }
        if (reopening.isEmpty()) return
        val containers = DejavuContainerStorage.get(appContext).records.value.orEmpty().map { it.contextId }.toSet()
        val now = System.currentTimeMillis()
        reopening.forEach { repository.expectTab(it.id) }
        store.dispatch(
            TabListAction.AddMultipleTabsAction(
                reopening.map { tab ->
                    createTab(
                        url = tab.url,
                        id = tab.id,
                        title = tab.title,
                        contextId = tab.contextId?.takeIf(containers::contains),
                        lastAccess = now,
                        createdAt = now,
                    )
                },
            ),
        )
    }

    /**
     * Puts the wallpaper pictures of [backup] back from [pictures] and gives their workspaces their
     * wallpapers. The user's own workspaces without a wallpaper in the backup lose theirs. Returns whether every
     * picture came back.
     */
    private suspend fun restoreWallpapers(pictures: File, backup: DejavuBackup): Boolean =
        withContext(Dispatchers.IO) {
            val wallpapers = WorkspaceWallpapers.get(appContext)
            val wanted = backup.wallpapers.filterKeys(backup.ownWorkspaceIds::contains)
                .filterValues { BackupZip.isPlainName(it.file) }
            val names = wanted.values.map { it.file }.toSet()
            for (name in names) {
                val destination = wallpapers.pictureFile(name)
                destination.parentFile?.mkdirs()
                if (!File(pictures, name).renameTo(destination)) return@withContext false
            }
            val state = WorkspaceRepository.get(appContext).state.value
            val devices = state.workspaces.filter { it.device != null }.map { it.id }.toSet()
            wallpapers.wallpapers.value.keys
                .filter { it !in devices && it !in wanted }
                .forEach { wallpapers.set(it, null) }
            wanted.forEach { (workspaceId, wallpaper) -> wallpapers.set(workspaceId, wallpaper) }
            true
        }

    /** Syncs workspaces the way [sync] says, with Zen or Firefox, without touching the account. */
    private fun restoreSync(sync: BackupSync?): Boolean {
        sync ?: return true
        val status = DejavuSync.status.value
        if (sync.enabled != status.enabled) DejavuSync.setEnabled(appContext, sync.enabled)
        if (sync.normalTabs != status.normalTabs) DejavuSync.setNormalTabs(appContext, sync.normalTabs)
        val source = sync.source
        if (source != null && source != status.source) DejavuSync.chooseSource(appContext, source)
        return true
    }

    /** The search engines the user added, as Firefox keeps them, by file name. */
    private fun searchEngineFiles(): Map<String, String> =
        File(appContext.filesDir, BackupSettingsFiles.SEARCH_ENGINES_FOLDER).listFiles().orEmpty()
            .filter {
                it.isFile && BackupStores.isSearchEngine(it.name) && it.length() <= BackupZip.MAX_SEARCH_ENGINE_SIZE
            }
            .sortedBy { it.name }
            .associate { it.name to it.readText() }

    /** The DataStore files of Firefox that hold settings, by file name, see [BackupStores.isDataStoreBackedUp]. */
    private fun dataStoreFiles(): Map<String, ByteArray> =
        File(appContext.filesDir, BackupStores.DATA_STORE_FOLDER).listFiles().orEmpty()
            .filter { file ->
                file.isFile && BackupZip.isPlainName(file.name) && BackupStores.isDataStoreBackedUp(file.name) &&
                    file.length() <= BackupStores.MAX_DATA_STORE_SIZE
            }
            .sortedBy { it.name }
            .associate { it.name to it.readBytes() }

    private fun versionName(): String = runCatching {
        appContext.packageManagerCompatHelper.getPackageInfoCompat(appContext.packageName, 0).versionName
    }.getOrNull().orEmpty()

    companion object {
        /**
         * Starts Dejavu again, so every restored setting is read anew and the prefs of about:config go in place, as
         * Firefox Labs restarts Firefox.
         */
        fun restart(context: Context) {
            val app = context.applicationContext
            runCatching {
                val component = checkNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName)?.component)
                app.startActivity(Intent.makeRestartActivityTask(component))
            }.onFailure { AutoBackup.resumeAfterFailedRestart() }.getOrThrow()
            Process.killProcess(Process.myPid())
        }
    }
}
