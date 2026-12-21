/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The backup file: a zip with backup.json, see [BackupJson], the pictures of the wallpapers in a folder named
 * wallpapers, the user's search engines in search-engines, and numbered extension packages in extensions.
 * Only the entries it expects are read, each up to a size and only with plain names, so a damaged or made up file can
 * neither fill the phone nor write outside the folders they go to.
 */
internal object BackupZip {
    const val MIME_TYPE = "application/zip"

    /** The types a backup to restore may have, as file managers name zip files in more than one way. */
    val OPEN_TYPES = arrayOf(MIME_TYPE, "application/x-zip-compressed", "application/octet-stream")

    /** backup.json holds more than this only when it is no backup. */
    const val MAX_JSON_SIZE = 32L * 1024 * 1024

    /** A wallpaper is a picture just big enough to cover a screen, well below this. */
    const val MAX_PICTURE_SIZE = 32L * 1024 * 1024

    /** A search engine is a short description of a site's search, with its icon. */
    const val MAX_SEARCH_ENGINE_SIZE = 1024L * 1024

    const val MAX_EXTENSIONS = 128
    private const val MAX_EXTENSION_SIZE = 64L * 1024 * 1024
    private const val MAX_EXTENSIONS_SIZE = 256L * 1024 * 1024
    private const val MAX_PICTURES_SIZE = 512L * 1024 * 1024
    private const val MAX_SEARCH_ENGINES_SIZE = 32L * 1024 * 1024
    private const val MAX_ENTRIES = 4096
    private const val MAX_ENTRY_NAME_LENGTH = 512
    private const val EXTENSION_FOLDER = "extensions/"

    private const val JSON_ENTRY = "backup.json"
    private const val WALLPAPER_FOLDER = "wallpapers/"
    private const val SEARCH_ENGINE_FOLDER = "search-engines/"
    private const val BUFFER_SIZE = 64 * 1024
    private val PLAIN_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._=-]*")

    /** The name of a backup of [kind] made at [time], like dejavu-backup-2026-11-14.zip. */
    fun name(time: Long, kind: BackupKind = BackupKind.MANUAL): String = when (kind) {
        BackupKind.MANUAL -> "dejavu-backup-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(time)) + ".zip"
        else -> "dejavu-${kind.key}-" + SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ROOT).format(Date(time)) + ".zip"
    }

    /** Whether [name] is a plain file name, with no folder in it, that a backup may give a file. */
    fun isPlainName(name: String): Boolean = PLAIN_NAME.matches(name) && !name.contains("..")

    /**
     * Whether the automatic backup named [name] is pinned: it stays in its folder, and the backups kept are counted
     * without it. The mark is in the name, so it stays with the file in a folder that outlives Dejavu.
     */
    fun isPinnedName(name: String): Boolean = name.endsWith(PINNED_SUFFIX + ZIP_EXTENSION)

    /** [name] with the mark of a pinned backup when [pinned], see [isPinnedName], or without it. */
    fun pinnedName(name: String, pinned: Boolean): String {
        val base = name.removeSuffix(ZIP_EXTENSION).removeSuffix(PINNED_SUFFIX)
        return base + (if (pinned) PINNED_SUFFIX else "") + ZIP_EXTENSION
    }

    private class Limits {
        private val names = mutableSetOf<String>()
        private var packages = 0
        private val json = Section(MAX_JSON_SIZE)
        private val pictures = Section(MAX_PICTURE_SIZE, MAX_PICTURES_SIZE)
        private val engines = Section(MAX_SEARCH_ENGINE_SIZE, MAX_SEARCH_ENGINES_SIZE)
        private val extensions = Section(MAX_EXTENSION_SIZE, MAX_EXTENSIONS_SIZE)
        private val other = Section(MAX_JSON_SIZE)

        fun next(name: String): Section {
            check(name.length <= MAX_ENTRY_NAME_LENGTH && names.size < MAX_ENTRIES && names.add(name))
            return when {
                name == JSON_ENTRY -> json
                name.startsWith(WALLPAPER_FOLDER) -> pictures
                name.startsWith(SEARCH_ENGINE_FOLDER) -> engines
                name.startsWith(EXTENSION_FOLDER) -> {
                    if (!name.endsWith('/')) check(++packages <= MAX_EXTENSIONS)
                    extensions
                }
                else -> other
            }
        }
    }

    private class Section(private val single: Long, private var remaining: Long = single) {
        val limit: Long get() = minOf(single, remaining)

        fun take(size: Long) {
            check(size in 0..limit)
            remaining -= size
        }
    }

    private class EntryInput(private val source: InputStream, private val limit: Long) : InputStream() {
        var size = 0L
            private set

        override fun read(): Int = source.read().also { if (it >= 0) count(1) }

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
            source.read(bytes, offset, length).also { if (it > 0) count(it) }

        private fun count(bytes: Int) {
            size += bytes
            check(size <= limit)
        }
    }

    private class Entry(val name: String, val size: Long, val open: () -> InputStream)

    /** Check the same limits as the reader before writing the first entry. */
    fun write(
        output: OutputStream,
        json: String,
        pictures: Map<String, File>,
        searchEngines: Map<String, String> = emptyMap(),
        extensions: List<File> = emptyList(),
    ) {
        val limits = Limits()
        val entries = mutableListOf<Entry>()
        fun add(name: String, size: Long, open: () -> InputStream) {
            limits.next(name).take(size)
            entries += Entry(name, size, open)
        }
        fun text(name: String, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            add(name, bytes.size.toLong()) { bytes.inputStream() }
        }
        text(JSON_ENTRY, json)
        pictures.filterKeys(::isPlainName).forEach { (name, file) ->
            add(WALLPAPER_FOLDER + name, file.length()) { file.inputStream() }
        }
        searchEngines.filterKeys(::isPlainName).forEach { (name, value) -> text(SEARCH_ENGINE_FOLDER + name, value) }
        extensions.forEachIndexed { index, file ->
            val size = file.length()
            check(size > 0)
            add("${EXTENSION_FOLDER}$index.xpi", size) { file.inputStream() }
        }
        ZipOutputStream(output.buffered()).use { zip ->
            entries.forEach { entry ->
                zip.putNextEntry(ZipEntry(entry.name))
                entry.open().use { check(EntryInput(it, entry.size).copyTo(zip, BUFFER_SIZE) == entry.size) }
                zip.closeEntry()
            }
        }
    }

    /** Drain even skipped entries through the limit. ZipInputStream.nextEntry otherwise inflates them unchecked. */
    private inline fun scan(input: InputStream, read: (String, InputStream) -> Unit) {
        val limits = Limits()
        val buffer = ByteArray(BUFFER_SIZE)
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val section = limits.next(entry.name)
                val stream = EntryInput(zip, section.limit)
                if (!entry.isDirectory) read(entry.name, stream)
                do {
                    val count = stream.read(buffer)
                } while (count >= 0)
                section.take(stream.size)
            }
        }
    }

    /** The backup.json of the backup in [input], or `null` if it is missing or invalid. */
    fun readJson(input: InputStream): String? {
        return try {
            scan(input) { name, stream ->
                if (name == JSON_ENTRY) return stream.readBytes().toString(Charsets.UTF_8)
            }
            null
        } catch (e: IllegalStateException) {
            null
        }
    }

    /** The search engines of the backup in [input], by file name. */
    fun readSearchEngines(input: InputStream): Map<String, String> {
        val engines = LinkedHashMap<String, String>()
        scan(input) { path, stream ->
            val name = path.removePrefix(SEARCH_ENGINE_FOLDER)
            if (path.startsWith(SEARCH_ENGINE_FOLDER) && isPlainName(name)) {
                engines[name] = stream.readBytes().toString(Charsets.UTF_8)
            }
        }
        return engines
    }

    /** Only generated names are used, even when a package name or add-on id in the archive is a path. */
    fun readExtensions(input: InputStream, files: List<File>) {
        val wanted = files.indices.associateBy { "${EXTENSION_FOLDER}$it.xpi" }.toMutableMap()
        scan(input) { path, stream ->
            val index = wanted.remove(path) ?: return@scan
            files[index].outputStream().use { check(stream.copyTo(it, BUFFER_SIZE) > 0) }
        }
        check(wanted.isEmpty())
    }

    /**
     * Gives [save] each picture of [names] that the backup in [input] holds in its folder of wallpapers, with its name
     * and its content. Other entries are skipped.
     */
    fun readPictures(input: InputStream, names: Set<String>, save: (String, InputStream) -> Unit) {
        scan(input) { path, stream ->
            val name = path.removePrefix(WALLPAPER_FOLDER)
            if (path.startsWith(WALLPAPER_FOLDER) && name in names && isPlainName(name)) save(name, stream)
        }
    }

    /**
     * Copies [input] to [file] through a file next to it, so a picture is never left half written under its own name.
     * Returns whether it was copied, which it is not when it is larger than [MAX_PICTURE_SIZE].
     */
    fun copyTo(input: InputStream, file: File): Boolean {
        val parent = file.parentFile ?: return false
        parent.mkdirs()
        val partial = File(parent, file.name + PARTIAL_SUFFIX)
        val copied = runCatching {
            partial.outputStream().use { output -> copyLimited(input, output, MAX_PICTURE_SIZE) }
        }.getOrDefault(false)
        if (copied && partial.renameTo(file)) return true
        partial.delete()
        return false
    }

    /** All of [input], or `null` when it holds more than [max] bytes. */
    fun readLimited(input: InputStream, max: Long): ByteArray? {
        val bytes = ByteArrayOutputStream()
        return if (copyLimited(input, bytes, max)) bytes.toByteArray() else null
    }

    /** Copies [input] to [output] while it holds at most [max] bytes; returns whether all of it fit. */
    private fun copyLimited(input: InputStream, output: OutputStream, max: Long): Boolean {
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        var read = input.read(buffer)
        while (read >= 0) {
            total += read
            if (total > max) return false
            output.write(buffer, 0, read)
            read = input.read(buffer)
        }
        return true
    }

    private const val PARTIAL_SUFFIX = ".part"
    private const val PINNED_SUFFIX = "-pinned"
    private const val ZIP_EXTENSION = ".zip"
}
