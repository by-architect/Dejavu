/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import androidx.core.content.edit
import java.io.File
import kotlinx.coroutines.runBlocking
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun file(dir: File, name: String, modified: Long = 0L) = File(dir, name).apply {
        writeText(name)
        if (modified > 0) setLastModified(modified)
    }

    @Test
    fun `automatic backups are named by when they were made and why`() {
        val time = java.util.Calendar.getInstance().apply { set(2026, 11, 12, 15, 30, 5) }.timeInMillis
        assertEquals("dejavu-auto-2026-12-12-153005.zip", BackupZip.name(time, BackupKind.AUTO))
        assertEquals("dejavu-before-restore-2026-12-12-153005.zip", BackupZip.name(time, BackupKind.BEFORE_RESTORE))
        assertEquals("dejavu-backup-2026-12-12.zip", BackupZip.name(time))
        assertTrue(BackupFolder.isAutomaticName("dejavu-auto-2026-12-12-153005.zip"))
        assertTrue(BackupFolder.isAutomaticName("dejavu-before-restore-2026-12-12-153005.zip"))
        assertFalse(BackupFolder.isAutomaticName("dejavu-backup-2026-12-12.zip"))
        assertFalse(BackupFolder.isAutomaticName("holiday.jpg"))
    }

    @Test
    fun `the folder lists its automatic backups newest first, and only them`() {
        val dir = folder.newFolder("backups")
        file(dir, "dejavu-auto-2026-12-10-080000.zip", modified = 3_000)
        file(dir, "dejavu-before-restore-2026-12-11-090000.zip", modified = 1_000)
        file(dir, "dejavu-auto-2026-12-12-100000.zip", modified = 2_000)
        file(dir, "dejavu-backup-2026-12-12.zip")
        file(dir, "notes.txt")

        val listed = BackupFolder.Internal(dir).list()

        assertEquals(
            listOf(
                "dejavu-auto-2026-12-12-100000.zip",
                "dejavu-before-restore-2026-12-11-090000.zip",
                "dejavu-auto-2026-12-10-080000.zip",
            ),
            listed.map { it.name },
        )
        assertEquals(BackupKind.BEFORE_RESTORE, listed[1].kind)
        assertEquals(BackupKind.AUTO, listed[0].kind)
    }

    @Test
    fun `only the newest backups stay`() {
        val dir = folder.newFolder("backups")
        (1..7).forEach { day -> file(dir, "dejavu-auto-2026-12-0$day-120000.zip") }
        file(dir, "dejavu-backup-2026-12-01.zip")

        AutoBackup.prune(BackupFolder.Internal(dir), keep = 3)

        assertEquals(
            listOf(
                "dejavu-auto-2026-12-05-120000.zip",
                "dejavu-auto-2026-12-06-120000.zip",
                "dejavu-auto-2026-12-07-120000.zip",
                "dejavu-backup-2026-12-01.zip",
            ),
            dir.list()!!.sorted(),
        )

        AutoBackup.prune(BackupFolder.Internal(dir), keep = 0)
        assertEquals(1, BackupFolder.Internal(dir).list().size)
    }

    @Test
    fun `pinned backups stay and are not counted with the ones kept`() {
        val dir = folder.newFolder("backups")
        (1..7).forEach { day -> file(dir, "dejavu-auto-2026-12-0$day-120000.zip") }
        file(dir, "dejavu-before-restore-2026-12-01-090000-pinned.zip")

        val second = BackupFolder.Internal(dir).list().single { it.name == "dejavu-auto-2026-12-02-120000.zip" }
        assertTrue(runBlocking { AutoBackup.setPinned(second, pinned = true) })
        AutoBackup.prune(BackupFolder.Internal(dir), keep = 3)

        assertEquals(
            listOf(
                "dejavu-auto-2026-12-07-120000.zip",
                "dejavu-auto-2026-12-06-120000.zip",
                "dejavu-auto-2026-12-05-120000.zip",
                "dejavu-auto-2026-12-02-120000-pinned.zip",
                "dejavu-before-restore-2026-12-01-090000-pinned.zip",
            ),
            BackupFolder.Internal(dir).list().map { it.name },
        )
        val listed = BackupFolder.Internal(dir).list()
        assertEquals(listOf(false, false, false, true, true), listed.map { it.pinned })
        assertEquals(BackupKind.BEFORE_RESTORE, listed.last().kind)
    }

    @Test
    fun `an unpinned backup goes once it is older than the ones kept`() {
        val dir = folder.newFolder("backups")
        file(dir, "dejavu-auto-2026-12-01-120000-pinned.zip")
        (2..4).forEach { day -> file(dir, "dejavu-auto-2026-12-0$day-120000.zip") }

        val pinned = BackupFolder.Internal(dir).list().single { it.pinned }
        assertTrue(runBlocking { AutoBackup.setPinned(pinned, pinned = false) })
        assertTrue(File(dir, "dejavu-auto-2026-12-01-120000.zip").exists())
        AutoBackup.prune(BackupFolder.Internal(dir), keep = 3)

        assertEquals(
            listOf(
                "dejavu-auto-2026-12-02-120000.zip",
                "dejavu-auto-2026-12-03-120000.zip",
                "dejavu-auto-2026-12-04-120000.zip",
            ),
            dir.list()!!.sorted(),
        )
    }

    @Test
    fun `the pin of a backup is a mark at the end of its name`() {
        val name = "dejavu-auto-2026-12-12-100000.zip"
        val pinned = BackupZip.pinnedName(name, pinned = true)
        assertEquals("dejavu-auto-2026-12-12-100000-pinned.zip", pinned)
        assertEquals(pinned, BackupZip.pinnedName(pinned, pinned = true))
        assertEquals(name, BackupZip.pinnedName(pinned, pinned = false))
        assertEquals(name, BackupZip.pinnedName(name, pinned = false))
        assertTrue(BackupZip.isPinnedName(pinned))
        assertFalse(BackupZip.isPinnedName(name))
        assertTrue(BackupFolder.isAutomaticName(pinned))
    }

    @Test
    fun `a backup in the folder opens and deletes`() {
        val dir = folder.newFolder("backups")
        val made = BackupFolder.Internal(dir)
        made.create("dejavu-auto-2026-12-12-100000.zip").use { it.write("zip".toByteArray()) }
        val listed = made.list().single()
        assertEquals("zip", listed.open().use { String(it.readBytes()) })
        assertEquals(3L, listed.size)
        assertTrue(listed.delete())
        assertTrue(made.list().isEmpty())
    }

    @Test
    fun `restoring is told once Dejavu started again`() {
        val prefs = testContext.getSharedPreferences(AutoBackup.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        AutoBackup.restored(testContext, complete = false)
        assertEquals(false, prefs.all["restored"])
    }

    @Test
    fun `the settings of automatic backups belong to this phone and are not backed up`() {
        assertTrue(AutoBackup.PREFS_NAME in BackupStores.LEFT_OUT)
        assertNull(BackupStores.PREFS.firstOrNull { it.fileName(testContext) == AutoBackup.PREFS_NAME })
    }

    @Test
    fun `automatic backups are on and keep ten by default`() {
        testContext.getSharedPreferences(AutoBackup.PREFS_NAME, Context.MODE_PRIVATE).edit(commit = true) { clear() }
        AutoBackup.refreshStatus(testContext)
        val status = AutoBackup.status.value
        assertTrue(status.enabled)
        assertEquals(10, status.keep)
        assertNull(status.folder)
        assertEquals(0L, status.lastAt)
    }
}
