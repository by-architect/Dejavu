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
 */
internal class BackupFile(
    val name: String,
    val modifiedAt: Long,
    val size: Long,
    val open: () -> InputStream,
    val delete: () -> Boolean,
) {
    /** Why it was made, as its name tells. */
    val kind: BackupKind?
        get() = BackupKind.entries.firstOrNull { it != BackupKind.MANUAL && name.startsWith("dejavu-${it.key}-") }
}

/**
 * The folder automatic backups go to: one inside Dejavu, which goes when Dejavu is uninstalled, or one the user picked,
 * through Android's own file picker, which stays.
 */
internal sealed interface BackupFolder {
    /** The backups of the folder that Dejavu made by itself, newest first. */
    fun list(): List<BackupFile>

    /** A new file named [name] to write a backup to. */
    fun create(name: String): OutputStream

    /** A folder inside Dejavu's own storage. */
    class Internal(private val dir: File) : BackupFolder {
        override fun list(): List<BackupFile> =
            dir.listFiles().orEmpty()
                .filter { it.isFile && isAutomaticName(it.name) }
                .map { file ->
                    BackupFile(file.name, file.lastModified(), file.length(), file::inputStream, file::delete)
                }
                .sortedWith(NEWEST_FIRST)

        override fun create(name: String): OutputStream {
            dir.mkdirs()
            return File(dir, name).outputStream()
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
                    val name = cursor.getString(1) ?: continue
                    if (!isAutomaticName(name)) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
                    files += BackupFile(
                        name = name,
                        modifiedAt = cursor.getLong(2),
                        size = cursor.getLong(3),
                        open = { resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString()) },
                        delete = {
                            runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
                        },
                    )
                }
            } ?: throw FileNotFoundException(treeUri.toString())
            return files.sortedWith(NEWEST_FIRST)
        }

        override fun create(name: String): OutputStream {
            val uri = DocumentsContract.createDocument(resolver, folderUri, BackupZip.MIME_TYPE, name)
                ?: throw FileNotFoundException(name)
            return resolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException(uri.toString())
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

        // The names of automatic backups tell when they were made, to the second, whatever the folder says.
        private val NEWEST_FIRST = compareByDescending<BackupFile> { TIME_IN_NAME.find(it.name)?.value.orEmpty() }
            .thenByDescending { it.modifiedAt }

        /** Whether [name] is the name of a backup Dejavu made by itself, see [BackupZip.name]. */
        fun isAutomaticName(name: String): Boolean =
            BackupKind.entries.any { it != BackupKind.MANUAL && name.startsWith("dejavu-${it.key}-") } &&
                name.endsWith(".zip")
    }
}
