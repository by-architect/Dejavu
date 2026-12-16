/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import org.json.JSONObject

/**
 * A backup Zen makes in its backup folder, Restore Firefox, the way Firefox does: an HTML page, named like
 * "Zen BrowserBackup_Default Profile_e334c49c_20261122-161613.569.html", that tells how to restore it when opened.
 * After the page, in a comment, comes a MIME message with archive.json, which tells when the backup was made and
 * whether a password protects it, and archive.zip, a copy of the profile's files in folders like sessionstore and
 * preferences, in base64, a line for each MiB. Only what bringing workspaces in needs is read, see [WANTED], as the
 * lines go by.
 */
internal object ZenBackupArchive {
    /** What reading a backup found. */
    sealed interface Read {
        /**
         * What the backup holds of the profile.
         *
         * @property files The files Dejavu brings workspaces from, the session last, see [ZenFiles.profileOf].
         * @property createdAt When the backup was made, in milliseconds, or `null` when it does not say.
         */
        class Found(val files: List<ZenFile>, val createdAt: Long?) : Read

        /** A password protects the backup, which Dejavu cannot open. */
        data object Encrypted : Read

        /** The file is no such backup, or a damaged one. */
        data object NotBackup : Read
    }

    /** Whether [name] is the name of a backup Zen or Firefox made, see [ZenBackupArchive]. */
    fun isBackupName(name: String): Boolean = BACKUP_NAME.matches(name)

    /** When the backup named [name] was made, as its name tells, in a form that sorts by time; `null` without one. */
    fun timeInName(name: String): String? = TIME_IN_NAME.find(name)?.groupValues?.get(1)

    /** Reads the backup [input] holds, see [Read]. */
    fun read(input: InputStream): Read = runCatching { readArchive(Lines(input)) }.getOrDefault(Read.NotBackup)

    @Suppress("ReturnCount")
    private fun readArchive(lines: Lines): Read {
        if (!lines.skipTo(START_MARKER, MAX_PAGE_SIZE)) return Read.NotBackup
        val boundary = BOUNDARY.find(lines.headers().joinToString("\n"))?.groupValues?.get(1) ?: return Read.NotBackup
        val delimiter = "--$boundary"
        if (lines.nextText() != delimiter) return Read.NotBackup
        lines.headers()
        val json = buildString {
            var line = lines.nextText()
            while (line != null && line != delimiter) {
                append(line)
                if (length > MAX_JSON_SIZE) return Read.NotBackup
                line = lines.nextText()
            }
        }
        val archive = runCatching { JSONObject(json) }.getOrNull() ?: return Read.NotBackup
        val encryption = archive.opt("encConfig")
        if (encryption != null && encryption != JSONObject.NULL) return Read.Encrypted
        val createdAt = archive.optJSONObject("meta")?.text("date")?.let { date ->
            runCatching { Instant.parse(date).toEpochMilli() }.getOrNull()
        }
        val zipHeaders = lines.headers().joinToString("\n")
        if (!zipHeaders.contains(BASE64_ENCODING, ignoreCase = true)) return Read.NotBackup
        val files = readZip(Base64Lines(lines))
        return if (files.isEmpty()) Read.NotBackup else Read.Found(files, createdAt)
    }

    /**
     * The files of [WANTED] in the zip [input] holds, the session last: zen-sessions.jsonlz4 where there is one, as it
     * is what Zen's sidebar keeps, else Firefox's session file. Reading stops once a session and the containers are in.
     */
    private fun readZip(input: InputStream): List<ZenFile> {
        val found = ZipInputStream(input).use(::readWanted)
        val session = found[ZEN_SESSIONS] ?: found[FIREFOX_SESSION]
        return listOfNotNull(found[CONTAINERS], found[SYNC_IDS], session)
    }

    /** The files of [WANTED] that [zip] holds, by name, as far as it has to be read to find them. */
    private fun readWanted(zip: ZipInputStream): Map<String, ZenFile> {
        val found = HashMap<String, ZenFile>()
        var entry = zip.nextEntry
        while (entry != null) {
            val name = wantedName(entry)
            if (name != null && name !in found) {
                BackupZip.readLimited(zip, ZenFiles.MAX_SIZE)?.let(ZenFiles::read)?.let { found[name] = it }
            }
            val hasSession = ZEN_SESSIONS in found || FIREFOX_SESSION in found
            entry = if (hasSession && CONTAINERS in found) null else zip.nextEntry
        }
        return found
    }

    /** The name of the file [entry] is when it is one of [WANTED], outside the folders of older sessions. */
    private fun wantedName(entry: ZipEntry): String? {
        val name = entry.name.substringAfterLast('/')
        return name.takeIf { !entry.isDirectory && it in WANTED && !entry.name.contains(OLDER_COPIES) }
    }

    /** The lines of the file, as bytes, each up to [MAX_LINE_SIZE] long. */
    private class Lines(private val input: InputStream) {
        private val buffer = ByteArray(BUFFER_SIZE)
        private var start = 0
        private var end = 0
        private val line = ByteArrayOutputStream(INITIAL_LINE_SIZE)

        /** The next line without its end, or `null` at the end of the file. */
        fun next(): ByteArray? {
            line.reset()
            var any = false
            while (fill()) {
                any = true
                val newline = newlineIndex()
                val stop = if (newline < 0) end else newline
                if (line.size() + stop - start > MAX_LINE_SIZE) throw IOException("Line too long")
                line.write(buffer, start, stop - start)
                start = if (newline < 0) stop else newline + 1
                if (newline >= 0) return lineBytes()
            }
            return if (any) lineBytes() else null
        }

        /** Whether bytes wait in the buffer, reading more once it is used up; `false` at the end of the file. */
        private fun fill(): Boolean {
            if (start < end) return true
            start = 0
            end = input.read(buffer).coerceAtLeast(0)
            return end > 0
        }

        /** Where the next newline in the buffer is, or -1 when the line goes on past it. */
        private fun newlineIndex(): Int {
            for (index in start until end) {
                if (buffer[index] == NEWLINE) return index
            }
            return -1
        }

        private fun lineBytes(): ByteArray {
            val bytes = line.toByteArray()
            return if (bytes.isNotEmpty() && bytes.last() == RETURN) bytes.copyOf(bytes.size - 1) else bytes
        }

        fun nextText(): String? = next()?.toString(Charsets.UTF_8)?.trim()

        /** Skips the lines before [marker] and the marker itself; `false` when it is not in the first [max] bytes. */
        fun skipTo(marker: String, max: Long): Boolean {
            var read = 0L
            while (read <= max) {
                val text = next() ?: return false
                read += text.size + 1
                if (text.toString(Charsets.UTF_8).trim() == marker) return true
            }
            return false
        }

        /** The header lines of a part of the MIME message, up to the empty line after them. */
        fun headers(): List<String> = buildList {
            var text = nextText()
            while (!text.isNullOrEmpty()) {
                add(text)
                if (size > MAX_HEADERS) throw IOException("Too many headers")
                text = nextText()
            }
        }
    }

    /** The bytes the base64 lines of a part hold, each line decoded alone, up to the empty line or delimiter after. */
    private class Base64Lines(private val lines: Lines) : InputStream() {
        private var chunk = ByteArray(0)
        private var position = 0
        private var ended = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE_MASK
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            while (position >= chunk.size) {
                if (ended) return -1
                val line = lines.next()?.let(::trimmed)
                if (line == null || line.isEmpty() || line[0] == '-'.code.toByte()) {
                    ended = true
                    return -1
                }
                chunk = Base64.getDecoder().decode(line)
                position = 0
            }
            val count = minOf(length, chunk.size - position)
            System.arraycopy(chunk, position, buffer, offset, count)
            position += count
            return count
        }

        private fun trimmed(line: ByteArray): ByteArray {
            var end = line.size
            while (end > 0 && line[end - 1] <= ' '.code.toByte()) end--
            return if (end == line.size) line else line.copyOf(end)
        }
    }

    private const val START_MARKER = "<!-- Begin inline MIME --"
    private const val BASE64_ENCODING = "Content-Transfer-Encoding: base64"
    private val BOUNDARY = Regex("boundary=\"?([^\";\\s]+)\"?", RegexOption.IGNORE_CASE)
    private val BACKUP_NAME = Regex(".*Backup_.*\\.html?", RegexOption.IGNORE_CASE)
    private val TIME_IN_NAME = Regex("_(\\d{8}-\\d{6}(?:\\.\\d+)?)\\.html?$", RegexOption.IGNORE_CASE)

    private const val ZEN_SESSIONS = "zen-sessions.jsonlz4"
    private const val FIREFOX_SESSION = "sessionstore.jsonlz4"
    private const val CONTAINERS = "containers.json"
    private const val SYNC_IDS = "zen-spaces-sync.json"

    /** The files bringing workspaces in reads, by name, wherever in the zip they are. */
    private val WANTED = setOf(ZEN_SESSIONS, FIREFOX_SESSION, CONTAINERS, SYNC_IDS)

    /** The folders of older sessions, which are left out for the current one. */
    private const val OLDER_COPIES = "-backup"

    private const val BUFFER_SIZE = 256 * 1024
    private const val INITIAL_LINE_SIZE = 64 * 1024
    private const val BYTE_MASK = 0xFF
    private const val NEWLINE: Byte = 10
    private const val RETURN: Byte = 13

    /** A line of base64 holds a MiB, 1398104 characters; the lines of the page itself are short. */
    private const val MAX_LINE_SIZE = 4 * 1024 * 1024

    /** How far into the file the MIME message may start, after the page. */
    private const val MAX_PAGE_SIZE = 8L * 1024 * 1024

    private const val MAX_JSON_SIZE = 1024 * 1024
    private const val MAX_HEADERS = 64
}
