/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

/**
 * A backup file of the folder automatic backups go to.
 *
 * @property name Its file name, like dejavu-auto-2026-12-12-153000.zip.
 * @property modifiedAt When it was last written, in milliseconds.
 * @property size Its size in bytes.
 * @property open Opens it to read.
 * @property delete Deletes it, and tells whether it went.
 * @property rename Gives it another name, like the one that pins it, see [BackupZip.pinnedName], and tells whether it
 *   got it.
 */
internal class BackupFile(
    val name: String,
    val modifiedAt: Long,
    val size: Long,
    val open: () -> InputStream,
    val delete: () -> Boolean,
    val rename: (String) -> Boolean,
) {
    /** Why it was made, as its name tells. */
    val kind: BackupKind?
        get() = BackupKind.entries.firstOrNull { it != BackupKind.MANUAL && name.startsWith("dejavu-${it.key}-") }

    /** Whether the user pinned it, see [BackupZip.isPinnedName]. */
    val pinned: Boolean
        get() = BackupZip.isPinnedName(name)
}

/**
 * The folder automatic backups go to: one inside Dejavu, which goes when Dejavu is uninstalled, or one the user picked,
 * through Android's own file picker, which stays.
 */
internal sealed interface BackupFolder {
    /** The backups of the folder that Dejavu made by itself, newest first. */
    fun list(): List<BackupFile>

    /** Writes a new backup and removes just the new file if writing or closing it fails. */
    suspend fun write(name: String, save: suspend (OutputStream) -> Unit)

    /** A folder inside Dejavu's own storage. */
    class Internal(private val dir: File) : BackupFolder {
        override fun list(): List<BackupFile> =
            dir.listFiles().orEmpty()
                .filter { it.isFile && isAutomaticName(it.name) }
                .map { file ->
                    BackupFile(
                        name = file.name,
                        modifiedAt = file.lastModified(),
                        size = file.length(),
                        open = file::inputStream,
                        delete = file::delete,
                        rename = { name ->
                            val target = File(dir, name)
                            isAutomaticName(name) && !target.exists() && file.renameTo(target)
                        },
                    )
                }
                .sortedWith(NEWEST_FIRST)

        override suspend fun write(name: String, save: suspend (OutputStream) -> Unit) {
            dir.mkdirs()
            val file = File(dir, name)
            check(file.createNewFile())
            runCatching { file.outputStream().use { save(it) } }
                .onFailure { file.delete() }
                .getOrThrow()
        }
    }

    /**
     * A folder the user picked, which Dejavu may keep writing to, see
     * [android.content.Intent.ACTION_OPEN_DOCUMENT_TREE].
     */
    class Picked(private val context: Context, val treeUri: Uri) : BackupFolder {
        private val resolver = context.contentResolver
        private val folderUri: Uri =
            DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))

        /** Whether Dejavu may still write to the folder: not once it is gone, or the user took that back. */
        val isWritable: Boolean
            get() = resolver.persistedUriPermissions.any { it.uri == treeUri && it.isWritePermission } &&
                runCatching { list() }.isSuccess

        override fun list(): List<BackupFile> {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri),
            )
            val columns = arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_LAST_MODIFIED,
                Document.COLUMN_SIZE,
            )
            val files = mutableListOf<BackupFile>()
            resolver.query(children, columns, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(NAME_COLUMN) ?: continue
                    if (!isAutomaticName(name)) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(ID_COLUMN))
                    val open = { resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString()) }
                    files += BackupFile(
                        name = name,
                        modifiedAt = cursor.getLong(MODIFIED_COLUMN),
                        size = cursor.getLong(SIZE_COLUMN),
                        open = open,
                        delete = {
                            runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
                        },
                        rename = { newName -> isAutomaticName(newName) && rename(uri, open, newName) },
                    )
                }
            } ?: throw FileNotFoundException(treeUri.toString())
            return files.sortedWith(NEWEST_FIRST)
        }

        /**
         * Renames the backup at [uri] to [newName]. Where the folder cannot rename files, the backup is written anew
         * under that name from [open], and the old file goes.
         */
        private fun rename(uri: Uri, open: () -> InputStream, newName: String): Boolean {
            val renamed = runCatching { DocumentsContract.renameDocument(resolver, uri, newName) }.getOrNull()
            return renamed != null || copyAs(uri, open, newName)
        }

        /** Writes the backup at [uri] anew as [newName] from [open] and deletes it, or else deletes the copy. */
        private fun copyAs(uri: Uri, open: () -> InputStream, newName: String): Boolean {
            val copy = runCatching {
                DocumentsContract.createDocument(resolver, folderUri, BackupZip.MIME_TYPE, newName)
            }.getOrNull() ?: return false
            val copied = runCatching {
                val output = resolver.openOutputStream(copy, "wt") ?: throw FileNotFoundException(copy.toString())
                output.use { open().use { input -> input.copyTo(it) } }
            }.isSuccess
            runCatching { DocumentsContract.deleteDocument(resolver, if (copied) uri else copy) }
            return copied
        }

        override suspend fun write(name: String, save: suspend (OutputStream) -> Unit) {
            val uri = DocumentsContract.createDocument(resolver, folderUri, BackupZip.MIME_TYPE, name)
                ?: throw FileNotFoundException(name)
            runCatching {
                val output = resolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException(uri.toString())
                output.use { save(it) }
            }.onFailure {
                runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            }.getOrThrow()
        }

        /** What the file picker calls the folder, like Documents. */
        fun label(): String? = runCatching {
            resolver.query(folderUri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    companion object {
        private val TIME_IN_NAME = Regex("\\d{4}-\\d{2}-\\d{2}-\\d{6}")

        // The columns a picked folder lists its files with, in the order they are asked for.
        private const val ID_COLUMN = 0
        private const val NAME_COLUMN = 1
        private const val MODIFIED_COLUMN = 2
        private const val SIZE_COLUMN = 3

        // The names of automatic backups tell when they were made, to the second, whatever the folder says.
        private val NEWEST_FIRST = compareByDescending<BackupFile> { TIME_IN_NAME.find(it.name)?.value.orEmpty() }
            .thenByDescending { it.modifiedAt }

        /** Whether [name] is the name of a backup Dejavu made by itself, see [BackupZip.name]. */
        fun isAutomaticName(name: String): Boolean =
            BackupKind.entries.any { it != BackupKind.MANUAL && name.startsWith("dejavu-${it.key}-") } &&
                name.endsWith(".zip")
    }
}
