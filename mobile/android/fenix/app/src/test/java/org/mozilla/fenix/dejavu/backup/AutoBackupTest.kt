/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import androidx.core.content.edit
import io.mockk.coEvery
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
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
import org.mozilla.fenix.dejavu.workspaces.Workspace
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun file(dir: File, name: String, modified: Long = 0L) = File(dir, name).apply {
        writeText(name)
        if (modified > 0) setLastModified(modified)
    }

    private fun snapshot(kind: BackupKind) = DejavuBackup(
        appVersion = "5.0",
        createdAt = 1_800_000_000_000L,
        state = WorkspaceState(
            workspaces = listOf(Workspace("home", "Home", createdAt = 1L, updatedAt = 1L)),
            pins = emptyList(),
            activeWorkspaceId = "home",
            assignments = emptyMap(),
        ),
        tabs = emptyList(),
        containers = emptyList(),
        wallpapers = emptyMap(),
        settings = emptyMap(),
        customActions = emptyList(),
        sync = null,
        kind = kind,
    )

    @Test
    fun `starting after an interrupted restore clears only old staging directories`() {
        val cache = folder.newFolder("cache")
        val id = "c8216719-03da-4601-9df7-7da63041b7c7"
        val old = listOf("extension", "wallpaper").map {
            File(cache, "$it-restore-$id").apply {
                mkdir()
                file(this, "data")
                setLastModified(1_000L)
            }
        }
        val unrelated = File(cache, "wallpaper-restore-local").apply {
            mkdir()
            setLastModified(1_000L)
        }
        val current = File(cache, "extension-restore-${java.util.UUID.randomUUID()}").apply { mkdir() }
        clearInterruptedRestores(cache, 2_000L)
        assertTrue(old.none { it.exists() })
        assertTrue(current.exists())
        assertTrue(unrelated.exists())
    }

    @Test
    fun `a safety copy keeps the oldest restore source even when automatic backups are disabled`() = runBlocking {
        AutoBackup.setEnabled(testContext, false)
        AutoBackup.setKeep(testContext, 3)
        val dir = File(testContext.filesDir, "dejavu_backups").apply { mkdirs() }
        val existing = (1..3).map { day -> file(dir, "dejavu-auto-2026-12-0$day-120000.zip") }
        mockkConstructor(DejavuBackups::class)
        try {
            coEvery { anyConstructed<DejavuBackups>().collect(any()) } answers { snapshot(firstArg()) }

            assertTrue(AutoBackup.backUpBeforeRestore(testContext))
            assertTrue(existing.all { it.isFile })
            val copy = AutoBackup.list(testContext).single { it.kind == BackupKind.BEFORE_RESTORE }
            assertEquals(BackupJson.write(snapshot(BackupKind.BEFORE_RESTORE)), copy.open().use(BackupZip::readJson))
            assertFalse(AutoBackup.status.value.enabled)
            assertFalse(AutoBackup.backUpNow(testContext))
            assertFalse(AutoBackup.backUpBeforeRestore(testContext))
            AutoBackup.resumeAfterFailedRestart()
            assertTrue(AutoBackup.backUpNow(testContext))
        } finally {
            unmockkConstructor(DejavuBackups::class)
            AutoBackup.resumeAfterFailedRestart()
        }
    }

    @Test
    fun `cancelling a recovery copy clears running status and leaves backups available`() = runBlocking {
        mockkConstructor(DejavuBackups::class)
        try {
            coEvery { anyConstructed<DejavuBackups>().collect(any()) } throws CancellationException("Cancelled")
            val result = runCatching { AutoBackup.backUpBeforeRestore(testContext) }
            assertTrue(result.exceptionOrNull() is CancellationException)
            assertFalse(AutoBackup.status.value.running)
            assertFalse(AutoBackup.status.value.failed)

            coEvery { anyConstructed<DejavuBackups>().collect(any()) } answers { snapshot(firstArg()) }
            assertTrue(AutoBackup.backUpNow(testContext))
        } finally {
            unmockkConstructor(DejavuBackups::class)
        }
    }

    @Test
    fun `failed safety copies leave old backups intact and allow another backup`() = runBlocking {
        AutoBackup.setKeep(testContext, 3)
        val dir = File(testContext.filesDir, "dejavu_backups").apply { mkdirs() }
        val existing = (1..4).map { day -> file(dir, "dejavu-auto-2026-12-0$day-120000.zip") }
        val safety = snapshot(BackupKind.BEFORE_RESTORE)
        val blocked = File(dir, BackupZip.name(safety.createdAt, safety.kind)).apply { mkdir() }
        mockkConstructor(DejavuBackups::class)
        try {
            coEvery { anyConstructed<DejavuBackups>().collect(any()) } throws IOException("Collection failed")
            assertFalse(AutoBackup.backUpBeforeRestore(testContext))
            coEvery { anyConstructed<DejavuBackups>().collect(any()) } answers { snapshot(firstArg()) }
            assertFalse(AutoBackup.backUpBeforeRestore(testContext))
            assertTrue(AutoBackup.status.value.failed)
            assertFalse(AutoBackup.status.value.running)
            assertTrue(existing.all { it.isFile })
            assertTrue(blocked.isDirectory)

            assertTrue(AutoBackup.backUpNow(testContext))
            assertFalse(AutoBackup.status.value.failed)
            assertEquals(3, AutoBackup.list(testContext).size)
        } finally {
            unmockkConstructor(DejavuBackups::class)
        }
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
        assertFalse(BackupFolder.isAutomaticName("dejavu-ai-2026-12-12-153005.zip"))
        assertFalse(BackupFolder.isAutomaticName("holiday.jpg"))
    }

    @Test
    fun `writing twice in the same second leaves the earlier backup and its pin intact`() = runBlocking {
        val dir = File(testContext.filesDir, "dejavu_backups").apply { mkdirs() }
        val backup = snapshot(BackupKind.AUTO)
        val name = BackupZip.name(backup.createdAt, backup.kind)
        val pinned = file(dir, BackupZip.pinnedName(name, pinned = true))
        mockkConstructor(DejavuBackups::class)
        try {
            coEvery { anyConstructed<DejavuBackups>().collect(any()) } returns backup
            assertTrue(AutoBackup.backUpNow(testContext))
            assertTrue(AutoBackup.backUpNow(testContext))
            val files = AutoBackup.list(testContext)
            assertEquals(3, files.size)
            assertEquals(pinned.name, pinned.readText())
            assertTrue(AutoBackup.setPinned(files.single { it.pinned }, pinned = false))
            assertEquals(pinned.name, File(dir, name).readText())
        } finally {
            unmockkConstructor(DejavuBackups::class)
        }
    }

    @Test
    fun `a failed write removes its own partial file and cannot overwrite an existing backup`() = runBlocking {
        val dir = folder.newFolder("backups")
        val storage = BackupFolder.Internal(dir)
        val original = file(dir, "dejavu-auto-2026-12-01-120000.zip")
        val failed = runCatching {
            storage.write("dejavu-auto-2026-12-02-120000.zip") {
                it.write(1)
                throw IOException("No space")
            }
        }
        assertTrue(failed.exceptionOrNull() is IOException)
        assertTrue(runCatching { storage.write(original.name) { it.write(2) } }.isFailure)
        assertEquals(listOf(original.name), dir.list()!!.toList())
        assertEquals(original.name, original.readText())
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
    fun `a burst of changes leaves one backup an hour instead of pushing older ones out`() {
        val dir = folder.newFolder("backups")
        file(dir, "dejavu-auto-2026-12-18-090000.zip")
        file(dir, "dejavu-auto-2026-12-19-210000.zip")
        (10..19).forEach { minute -> file(dir, "dejavu-auto-2026-12-20-23${minute}00.zip") }
        file(dir, "dejavu-auto-2026-12-20-231500-1.zip")
        file(dir, "dejavu-auto-2026-12-20-230500-pinned.zip")
        file(dir, "dejavu-auto-2026-12-20-231230-now.zip")
        file(dir, "dejavu-before-restore-2026-12-20-231000.zip")

        AutoBackup.prune(BackupFolder.Internal(dir), keep = 10)

        assertEquals(
            listOf(
                "dejavu-auto-2026-12-18-090000.zip",
                "dejavu-auto-2026-12-19-210000.zip",
                "dejavu-auto-2026-12-20-230500-pinned.zip",
                "dejavu-auto-2026-12-20-231230-now.zip",
                "dejavu-auto-2026-12-20-231900.zip",
                "dejavu-before-restore-2026-12-20-231000.zip",
            ),
            dir.list()!!.sorted(),
        )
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
        runBlocking { made.write("dejavu-auto-2026-12-12-100000.zip") { it.write("zip".toByteArray()) } }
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
