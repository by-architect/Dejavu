/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupZipLimitTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `every read pass bounds the data in skipped entries`() {
        val archive = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("search-engines/one.xml"))
                zip.write(ByteArray(BackupZip.MAX_SEARCH_ENGINE_SIZE.toInt() + 1))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("backup.json"))
                zip.write("{}".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        assertNull(BackupZip.readJson(archive.inputStream()))
        assertTrue(runCatching { BackupZip.readSearchEngines(archive.inputStream()) }.isFailure)
        assertTrue(runCatching { BackupZip.readPictures(archive.inputStream(), emptySet()) { _, _ -> } }.isFailure)
        assertTrue(runCatching { BackupZip.readExtensions(archive.inputStream(), emptyList()) }.isFailure)
    }

    @Test
    fun `the writer rejects excessive individual and combined picture sizes before the first byte`() {
        val file = folder.newFile("wallpaper")
        val output = ByteArrayOutputStream()
        RandomAccessFile(file, "rw").use { it.setLength(BackupZip.MAX_PICTURE_SIZE + 1) }
        assertTrue(runCatching { BackupZip.write(output, "{}", mapOf("one" to file)) }.isFailure)
        RandomAccessFile(file, "rw").use { it.setLength(BackupZip.MAX_PICTURE_SIZE) }
        val pictures = (1..17).associate { "picture$it" to file }
        assertTrue(runCatching { BackupZip.write(output, "{}", pictures) }.isFailure)
        assertEquals(0, output.size())
    }

    @Test
    fun `excessive file counts and oversized search engines are rejected by the writer`() {
        val file = folder.newFile("extension.xpi").apply { writeText("x") }
        val output = ByteArrayOutputStream()
        val packages = List(BackupZip.MAX_EXTENSIONS + 1) { file }
        assertTrue(runCatching { BackupZip.write(output, "{}", emptyMap(), extensions = packages) }.isFailure)
        val pictures = (1..4096).associate { "picture$it" to file }
        assertTrue(runCatching { BackupZip.write(output, "{}", pictures) }.isFailure)
        val engines = mapOf("one.xml" to "x".repeat(BackupZip.MAX_SEARCH_ENGINE_SIZE.toInt() + 1))
        assertTrue(runCatching { BackupZip.write(output, "{}", emptyMap(), engines) }.isFailure)
        assertEquals(0, output.size())
    }
}
