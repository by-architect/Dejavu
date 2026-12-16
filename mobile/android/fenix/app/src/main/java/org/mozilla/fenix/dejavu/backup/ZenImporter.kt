/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.selector.normalTabs
import mozilla.components.browser.state.state.createTab
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.containers.DejavuContainerStorage
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.sync.DejavuSync
import org.mozilla.fenix.dejavu.sync.LocalSpaces
import org.mozilla.fenix.dejavu.sync.LocalTab
import org.mozilla.fenix.dejavu.sync.TabOp
import org.mozilla.fenix.dejavu.sync.separatesEssentials
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.dejavu.workspaces.WorkspaceWallpapers
import org.mozilla.fenix.ext.components

/**
 * Brings the workspaces of a Zen profile into Dejavu, as [ZenImport] plans them: the containers they need first, then
 * the workspaces with their tabs together on the main thread.
 */
internal class ZenImporter(context: Context) {
    private val appContext: Context = context.applicationContext

    /**
     * Reads Zen's backup folder [treeUri], a folder the user picked: its newest backup, see [ZenBackupArchive], or else
     * the files of a Zen profile in it. Backups in the folders right inside it count too, for a folder picked a level
     * too high.
     */
    @Suppress("ReturnCount")
    suspend fun readFolder(treeUri: Uri): ZenFolderRead = withContext(Dispatchers.IO) {
        val top = runCatching { list(treeUri, DocumentsContract.getTreeDocumentId(treeUri)) }.getOrNull()
            ?: return@withContext ZenFolderRead.Gone
        readBackups(top)?.let { return@withContext it }
        readProfileFiles(top)?.let { return@withContext it }
        val inside = top.filter { it.isFolder }.flatMap { folder ->
            runCatching { list(treeUri, folder.id) }.getOrDefault(emptyList())
        }
        readBackups(inside) ?: ZenFolderRead.Empty
    }

    /** The newest of the backups among [documents] that reads, see [ZenBackupArchive], or `null` without one. */
    private fun readBackups(documents: List<FolderDocument>): ZenFolderRead? {
        val backups = documents
            .filter { !it.isFolder && ZenBackupArchive.isBackupName(it.name) }
            .sortedWith(
                compareByDescending<FolderDocument> { ZenBackupArchive.timeInName(it.name).orEmpty() }
                    .thenByDescending { it.modifiedAt },
            )
        // A backup still being copied to the phone does not read, so the one before it is tried.
        for (backup in backups.take(MAX_BACKUPS_TRIED)) {
            val read = runCatching { open(backup.uri).use(ZenBackupArchive::read) }
                .getOrDefault(ZenBackupArchive.Read.NotBackup)
            when (read) {
                is ZenBackupArchive.Read.Found ->
                    ZenFiles.profileOf(read.files)?.let { return ZenFolderRead.Found(it, read.createdAt) }
                ZenBackupArchive.Read.Encrypted -> return ZenFolderRead.Encrypted
                ZenBackupArchive.Read.NotBackup -> Unit
            }
        }
        return null
    }

    /**
     * The files of a Zen profile among [documents], or `null` without a session among them. zen-sessions.jsonlz4 counts
     * before Firefox's session file, as it is what Zen's sidebar keeps.
     */
    private fun readProfileFiles(documents: List<FolderDocument>): ZenFolderRead? {
        val files = documents
            .filter { !it.isFolder && it.name in PROFILE_FILES }
            .sortedByDescending { PROFILE_FILES.indexOf(it.name) }
            .mapNotNull { document ->
                runCatching {
                    open(document.uri).use { input ->
                        BackupZip.readLimited(input, ZenFiles.MAX_SIZE)?.let(ZenFiles::read)
                    }
                }.getOrNull()
            }
        return ZenFiles.profileOf(files)?.let { ZenFolderRead.Found(it, createdAt = null) }
    }

    private fun open(uri: Uri) =
        appContext.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())

    /** The files and folders in the folder [documentId] of the tree [treeUri]. */
    private fun list(treeUri: Uri, documentId: String): List<FolderDocument> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val documents = mutableListOf<FolderDocument>()
        appContext.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(ID_COLUMN) ?: continue
                documents += FolderDocument(
                    id = id,
                    uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id),
                    name = cursor.getString(NAME_COLUMN).orEmpty(),
                    isFolder = cursor.getString(TYPE_COLUMN) == DocumentsContract.Document.MIME_TYPE_DIR,
                    modifiedAt = cursor.getLong(MODIFIED_COLUMN),
                )
            }
        } ?: throw FileNotFoundException(treeUri.toString())
        return documents
    }

    /** What bringing [profile] in would bring, with Dejavu's containers as they are now. */
    suspend fun preview(profile: ZenProfile): ZenImport.Summary = plan(profile, includeUnpinned = false).summary

    /**
     * Brings [profile] in, next to the workspaces here or, with [replace], in place of the user's own, with Zen's tabs
     * that are not pinned when [includeUnpinned]. Replacing makes the next sync with Zen start over, see
     * [DejavuSync.replacingWorkspaces], so it does not delete on Zen what was replaced here, and the replaced
     * workspaces lose their wallpapers, like deleted ones. Essentials then go per container when Zen's look like it,
     * unless the user chose.
     */
    suspend fun import(profile: ZenProfile, includeUnpinned: Boolean, replace: Boolean) {
        val storage = DejavuContainerStorage.get(appContext)
        val plan = plan(profile, includeUnpinned)
        plan.containers.forEach { storage.saveContainer(it.contextId, it.name, it.color, it.icon) }
        val containerIds = storage.records.value.orEmpty().filterNot { it.temporary }.map { it.contextId }.toSet()
        val change: suspend () -> Unit = {
            withContext(Dispatchers.Main) { applyPlan(plan, containerIds, includeUnpinned, replace) }
        }
        if (replace) {
            // Starting the next sync over deletes what sync kept, so it is off the main thread.
            withContext(Dispatchers.IO) {
                DejavuSync.replacingWorkspaces(change)
                dropWallpapersOfGoneWorkspaces()
            }
        } else {
            change()
        }
        val local = LocalSpaces(WorkspaceRepository.get(appContext).state.value, storage.records.value.orEmpty())
        local.separatesEssentials()?.let { DejavuSettings.get(appContext).setEssentialsPerContainerFromSync(it) }
    }

    private fun dropWallpapersOfGoneWorkspaces() {
        val workspaceIds = WorkspaceRepository.get(appContext).state.value.workspaces.map { it.id }.toSet()
        val wallpapers = WorkspaceWallpapers.get(appContext)
        wallpapers.wallpapers.value.keys.filterNot(workspaceIds::contains).forEach { wallpapers.set(it, null) }
    }

    private suspend fun plan(profile: ZenProfile, includeUnpinned: Boolean): ZenImport.Plan =
        withContext(Dispatchers.IO) {
            val storage = DejavuContainerStorage.get(appContext)
            storage.load()
            ZenImport.plan(ZenRecords(profile, includeUnpinned), storage.records.value.orEmpty()) { container ->
                appContext.getString(container.label)
            }
        }

    /** Changes the workspaces as [plan] says and opens the tabs it brings, without loading them. */
    private fun applyPlan(plan: ZenImport.Plan, containerIds: Set<String>, includeUnpinned: Boolean, replace: Boolean) {
        val repository = WorkspaceRepository.get(appContext)
        val store = appContext.components.core.store
        val now = System.currentTimeMillis()
        val openTabs = store.state.normalTabs.map { tab ->
            LocalTab(
                id = tab.id,
                url = tab.content.url,
                title = tab.content.title,
                contextId = tab.contextId,
                awake = tab.engineState.engineSession != null,
            )
        }
        val defaultName = appContext.getString(R.string.dejavu_workspace_default_name)
        val result = repository.update { state ->
            val applied =
                ZenImport.applyPlan(plan, state, openTabs, containerIds, includeUnpinned, replace, defaultName, now)
            applied.state to applied
        }
        val opening = result.tabOps.filterIsInstance<TabOp.Open>()
            .filter { store.state.findTab(it.id) == null }
            .distinctBy { it.id }
        if (opening.isEmpty()) return
        opening.forEach { repository.expectTab(it.id) }
        store.dispatch(
            TabListAction.AddMultipleTabsAction(
                opening.map { op ->
                    createTab(
                        url = op.url,
                        id = op.id,
                        title = op.title,
                        contextId = op.contextId,
                        lastAccess = now,
                        createdAt = now,
                    )
                },
            ),
        )
    }
}

/** What Zen's backup folder holds, see [ZenImporter.readFolder]. */
internal sealed interface ZenFolderRead {
    /**
     * The workspaces of the newest backup, or of the files of a Zen profile.
     *
     * @property profile What the backup or the files hold.
     * @property createdAt When the backup was made, in milliseconds, or `null` when it does not say.
     */
    class Found(val profile: ZenProfile, val createdAt: Long?) : ZenFolderRead

    /** A password protects the newest backup, which Dejavu cannot open. */
    data object Encrypted : ZenFolderRead

    /** The folder holds no backup of Zen, nor the files of a Zen profile. */
    data object Empty : ZenFolderRead

    /** The folder cannot be read any more, as when it was deleted or Dejavu may no longer open it. */
    data object Gone : ZenFolderRead
}

/** A file or folder in a folder the user picked. */
private class FolderDocument(
    val id: String,
    val uri: Uri,
    val name: String,
    val isFolder: Boolean,
    val modifiedAt: Long,
)

/**
 * The files of a Zen profile the import reads, the one that tells most first. They are read the other way round, as the
 * session read last counts, see [ZenFiles.profileOf].
 */
private val PROFILE_FILES = listOf(
    "zen-sessions.jsonlz4",
    "sessionstore.jsonlz4",
    "containers.json",
    "zen-spaces-sync.json",
)

private const val MAX_BACKUPS_TRIED = 3

// The columns a folder is listed with, in the order they are asked for.
private const val ID_COLUMN = 0
private const val NAME_COLUMN = 1
private const val TYPE_COLUMN = 2
private const val MODIFIED_COLUMN = 3
