/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import mozilla.components.concept.engine.CancellableOperation
import mozilla.components.feature.addons.Addon
import mozilla.components.feature.addons.AddonManager
import mozilla.components.support.test.robolectric.testContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class ExtensionBackupTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val manual = BackupExtension("offline@example.org", "1.2", true)
    private val store = BackupExtension("{a0dd1000-cd60-4b64-9260-0acfc9e21631}", "2.5", false)
    private val page = BackupTab("page", "https://example.org", "page", null, "w")
    private val installed = Addon(
        id = manual.id,
        installedState = Addon.InstalledState(manual.id, manual.version, optionsPageUrl = null, enabled = true),
    )

    private fun managerInstalling(addon: Addon): AddonManager {
        val manager = mockk<AddonManager>()
        coEvery { manager.getAddonByID(manual.id) } returns null
        every { manager.installAddon(any(), any(), any(), any()) } answers {
            arg<(Addon) -> Unit>(2)(addon)
            CancellableOperation.Noop()
        }
        return manager
    }

    private fun backup(extensions: List<BackupExtension>) = DejavuBackup(
        appVersion = "5.0",
        createdAt = 1,
        state = WorkspaceState(
            workspaces = listOf(Workspace(id = "w", name = "Main", createdAt = 1, updatedAt = 1)),
            activeWorkspaceId = "w",
            pins = emptyList(),
            assignments = emptyMap(),
        ),
        tabs = listOf(page, page.copy(id = "setup", url = "moz-extension://local/welcome")),
        containers = emptyList(),
        wallpapers = emptyMap(),
        settings = emptyMap(),
        customActions = null,
        sync = null,
        extensions = extensions,
    )

    private fun packageBytes(extension: BackupExtension, key: String) = archive(
        "manifest.json",
        JSONObject().put("version", extension.version)
            .put(key, JSONObject().put("gecko", JSONObject().put("id", extension.id))).toString(),
    )

    private fun archive(name: String, contents: String): ByteArray = ByteArrayOutputStream().also { output ->
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(contents.toByteArray())
            zip.closeEntry()
        }
    }.toByteArray()

    private fun record(extension: BackupExtension) = extension.toJson()
        .put("type", "extension")
        .put("location", "app-profile")
        .put("userDisabled", extension.disabled)

    @Test
    fun `manual and store packages round trip with their state and no profile paths`() {
        val profile = folder.newFolder("profile")
        File(profile, "extensions").mkdir()
        val source = manual.packageFile(profile).apply { writeBytes(packageBytes(manual, "applications")) }
        store.packageFile(profile).writeBytes(packageBytes(store, "browser_specific_settings"))
        val records = JSONArray()
            .put(record(store))
            .put(record(manual).put("sourceURI", "file:///sdcard/offline.xpi"))
            .put(record(manual.copy(id = "missing@example.org")))
            .put(record(manual.copy(id = "../outside")))
        File(profile, ExtensionBackup.DATABASE).writeText(JSONObject().put("addons", records).toString())

        val extensions = ExtensionBackup.collect(profile)
        assertEquals(listOf(manual, store), extensions)
        val snapshot = backup(extensions)
        assertEquals(2, snapshot.summary.extensions)
        assertEquals(1, snapshot.summary.tabs)
        val json = BackupJson.write(snapshot)
        assertFalse(json.contains("file:///"))
        assertFalse(json.contains("moz-extension:"))
        val zip = ByteArrayOutputStream().also { output ->
            BackupZip.write(output, json, emptyMap(), extensions = ExtensionBackup.files(profile, extensions))
        }.toByteArray()

        val restored = BackupJson.read(BackupZip.readJson(zip.inputStream())!!, "Main", 2) as BackupRead.Found
        assertEquals(extensions, restored.backup.extensions)
        val files = listOf(folder.newFile("first.xpi"), folder.newFile("second.xpi"))
        BackupZip.readExtensions(zip.inputStream(), files)
        assertArrayEquals(source.readBytes(), files.first().readBytes())
        assertTrue(ExtensionBackup.matches(manual, files.first()))
        assertTrue(ExtensionBackup.matches(store, files.last()))
        assertFalse(ExtensionBackup.matches(manual.copy(version = "2"), files.first()))
        assertFalse(ExtensionBackup.matches(manual.copy(id = "other"), files.first()))
        source.writeBytes(packageBytes(manual.copy(version = "3"), "applications"))
        assertTrue(runCatching { ExtensionBackup.files(profile, extensions) }.isFailure)
    }

    @Test
    fun `built in hidden and temporary extensions are excluded even if a package exists`() {
        val profile = folder.newFolder("profile")
        File(profile, "extensions").mkdir()
        manual.packageFile(profile).writeBytes(packageBytes(manual, "applications"))
        val addons = JSONArray()
            .put(record(manual).put("location", "app-builtin"))
            .put(record(manual).put("location", "app-temporary"))
            .put(record(manual).put("hidden", true))
            .put(record(manual).put("type", "theme"))
        File(profile, ExtensionBackup.DATABASE).writeText(JSONObject().put("addons", addons).toString())
        assertTrue(ExtensionBackup.collect(profile).isEmpty())
        assertTrue(ExtensionBackup.collect(null).isEmpty())
    }

    @Test
    fun `older backups skip profile specific extension tabs and load web tabs`() {
        val json = BackupJson.toJson(backup(emptyList())).apply {
            remove("extensions")
            getJSONArray("tabs").put(
                JSONObject().put("id", "old").put("workspaceId", "w").put("url", "Moz-Extension://old/page"),
            )
        }
        val restored = (BackupJson.read(json.toString(), "Main", 2) as BackupRead.Found).backup
        assertTrue(restored.extensions.isEmpty())
        assertEquals(1, restored.summary.tabs)
        assertEquals(listOf(page), BackupRestore.tabsToOpen(restored, emptySet()))
    }

    @Test
    fun `version changes and disabling an extension both trigger new automatic backups`() {
        fun fingerprint(item: BackupExtension) = BackupJson.fingerprint(BackupJson.toJson(backup(listOf(item))))
        assertNotEquals(fingerprint(manual), fingerprint(manual.copy(disabled = false)))
        assertNotEquals(fingerprint(manual), fingerprint(manual.copy(version = "2")))
    }

    @Test
    fun `duplicate or malformed extension identifiers cannot shift package numbers`() {
        val json = BackupJson.toJson(backup(listOf(manual)))
        json.getJSONArray("extensions").put(manual.toJson())
        assertEquals(BackupRead.NotBackup, BackupJson.read(json.toString(), "Main", 2))
        listOf("../x", "a/b", "a\\b", "..", "x\u0000", "").forEach { id ->
            val item = manual.copy(id = id).toJson()
            assertNull(ExtensionBackup.read(JSONObject().put("extensions", JSONArray().put(item))))
        }
        assertNull(ExtensionBackup.read(JSONObject().put("extensions", JSONArray().put("invalid"))))
    }

    @Test
    fun `disabled extensions are disabled before waiting for the installation dialog`() = runTest {
        val manager = managerInstalling(installed)
        val disabled = installed.copy(installedState = checkNotNull(installed.installedState).copy(enabled = false))
        val events = mutableListOf<String>()
        every { manager.disableAddon(installed, any(), any(), any()) } answers {
            events += "disabled"
            arg<(Addon) -> Unit>(2)(disabled)
        }
        val restored = ExtensionBackup.restoreOne(manager, manual, folder.newFile()) { events += "dialog" }
        assertTrue(restored)
        assertEquals(listOf("disabled", "dialog"), events)
        verify(exactly = 0) { manager.uninstallAddon(any(), any(), any()) }
    }

    @Test
    fun `failure or timeout disabling a new package rolls back only that installation`() = runTest {
        for (timeout in listOf(false, true)) {
            val manager = managerInstalling(installed)
            every { manager.disableAddon(installed, any(), any(), any()) } answers {
                if (!timeout) arg<(Throwable) -> Unit>(3)(IllegalStateException("Disable failed"))
            }
            every { manager.uninstallAddon(installed, any(), any()) } answers { arg<() -> Unit>(1)() }
            assertFalse(ExtensionBackup.restoreOne(manager, manual, folder.newFile()) {})
            verify(exactly = 1) { manager.uninstallAddon(installed, any(), any()) }
        }
    }

    @Test
    fun `an existing extension is never replaced disabled or removed`() = runTest {
        val manager = mockk<AddonManager>()
        coEvery { manager.getAddonByID(manual.id) } returns installed
        assertTrue(ExtensionBackup.restoreOne(manager, manual, folder.newFile()) { error("unexpected dialog") })
        verify(exactly = 0) {
            manager.installAddon(any(), any(), any(), any())
            manager.disableAddon(any(), any(), any(), any())
            manager.uninstallAddon(any(), any(), any())
        }
    }

    @Test
    fun `a mismatched package cannot disable or remove an unrelated extension`() = runTest {
        val manager = managerInstalling(installed.copy(id = store.id))
        assertFalse(ExtensionBackup.restoreOne(manager, manual, folder.newFile()) { error("unexpected dialog") })
        verify(exactly = 0) {
            manager.disableAddon(any(), any(), any(), any())
            manager.uninstallAddon(any(), any(), any())
        }
    }

    @Test
    fun `extension preflight validates every package and releases the private cache on success or failure`() {
        val source = folder.newFile("manual.xpi").apply { writeBytes(packageBytes(manual, "applications")) }
        val archive = ByteArrayOutputStream().also { output ->
            BackupZip.write(output, "{}", emptyMap(), extensions = listOf(source))
        }.toByteArray()
        fun staged() = testContext.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("extension-restore-") }
        val before = staged()
        ExtensionBackup.stage(testContext, { error("should not read") }, emptyList()).use {
            assertEquals(before, staged())
        }
        ExtensionBackup.stage(testContext, { archive.inputStream() }, listOf(manual)).use {
            assertEquals(before.size + 1, staged().size)
        }
        assertEquals(before, staged())
        for (extensions in listOf(listOf(store), listOf(manual, store))) {
            val result = runCatching { ExtensionBackup.stage(testContext, { archive.inputStream() }, extensions) }
            assertTrue(result.isFailure)
            assertEquals(before, staged())
        }
    }

    @Test
    fun `missing empty and unexpected files are rejected without extracting paths`() {
        val target = File(folder.root, "one.xpi")
        for (name in listOf("extensions/../outside", "extensions/1.xpi", "extensions/0.xpi")) {
            val input = archive(name, if (name == "extensions/0.xpi") "" else "bad").inputStream()
            assertTrue(runCatching { BackupZip.readExtensions(input, listOf(target)) }.isFailure)
        }
        assertFalse(File(folder.root, "outside").exists())
    }
}
