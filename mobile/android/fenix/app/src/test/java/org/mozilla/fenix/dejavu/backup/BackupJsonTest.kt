/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.os.Build
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import mozilla.components.browser.state.state.ContainerState
import mozilla.components.concept.engine.permission.SitePermissions
import mozilla.components.support.test.robolectric.testContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.actions.CustomAction
import org.mozilla.fenix.dejavu.actions.CustomHeader
import org.mozilla.fenix.dejavu.actions.HttpMethod
import org.mozilla.fenix.dejavu.actions.ShareTarget
import org.mozilla.fenix.dejavu.containers.ContainerColor
import org.mozilla.fenix.dejavu.settings.DejavuAppIcon
import org.mozilla.fenix.dejavu.sync.DejavuSyncSource
import org.mozilla.fenix.dejavu.workspaces.PinKind
import org.mozilla.fenix.dejavu.workspaces.PinnedItem
import org.mozilla.fenix.dejavu.workspaces.Workspace
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class BackupJsonTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val state = WorkspaceState(
        workspaces = listOf(
            Workspace(id = "w1", name = "Work", icon = "💼", createdAt = 1, updatedAt = 2),
            Workspace(id = "w2", name = "Home", containerId = "c1", createdAt = 1, updatedAt = 2),
        ),
        pins = listOf(
            PinnedItem(
                id = "p1", workspaceId = "w1", parentId = null, kind = PinKind.TAB, title = "Docs",
                url = "https://docs.example", tabId = "t1", createdAt = 1, updatedAt = 2,
            ),
            PinnedItem(
                id = "e1", workspaceId = null, parentId = null, kind = PinKind.TAB, title = "Mail",
                url = "https://mail.example", essential = true, createdAt = 1, updatedAt = 2,
            ),
        ),
        activeWorkspaceId = "w2",
        assignments = mapOf("t1" to "w1", "t2" to "w2"),
    )

    private fun backup(
        createdAt: Long = 1_700_000_000_000,
        tabs: List<BackupTab> = listOf(BackupTab("t2", "https://news.example", "News", "c1", "w2")),
        state: WorkspaceState = this.state,
        settings: Map<String, Map<String, Any>> = mapOf(
            "dejavu" to mapOf("bars_layout" to "bottom", "awake_tab_limit" to 4, "animations" to false),
            "fenix" to mapOf(
                "pref_key_toolbar_bottom" to true,
                "pref_key_open_tabs_count_like" to 7L,
                "ratio" to 0.6f,
                "pref_key_disabled" to setOf("bing", "reddit"),
            ),
        ),
        geckoPrefs: Map<String, Any>? = mapOf("javascript.enabled" to false, "network.trr.mode" to 3, "ua" to "x"),
        appIcon: DejavuAppIcon? = null,
    ) = DejavuBackup(
        appVersion = "5.0.0",
        createdAt = createdAt,
        kind = BackupKind.AUTO,
        state = state,
        tabs = tabs,
        containers = listOf(BackupContainer("c1", "Banking", ContainerColor.GREEN, ContainerState.Icon.DOLLAR)),
        wallpapers = emptyMap(),
        settings = settings,
        customActions = listOf(
            CustomAction("a1", "Save", HttpMethod.POST, "https://api.example/save", listOf(CustomHeader("Authorization", "Bearer secret")), "{}"),
            CustomAction.shareAction("a2", "WhatsApp: Alice", ShareTarget("com.whatsapp", "com.whatsapp.Share", "+905551112233")),
        ),
        sync = BackupSync(enabled = true, normalTabs = false, source = DejavuSyncSource.ZEN),
        geckoPrefs = geckoPrefs,
        appIcon = appIcon,
        siteSettings = SiteSettings(
            sites = listOf(
                SitePermissions(
                    origin = "meet.example",
                    camera = SitePermissions.Status.ALLOWED,
                    microphone = SitePermissions.Status.BLOCKED,
                    autoplayAudible = SitePermissions.AutoplayStatus.ALLOWED,
                    savedAt = 5,
                ),
            ),
            gecko = listOf(JSONObject().put("uri", "https://a.example").put("principal", "p").put("perm", "trackingprotection").put("value", 1)),
        ),
        searchEngines = mapOf("ZW5naW5l.xml" to "<SearchPlugin/>"),
        dataStores = mapOf(
            "fenix_preferences.preferences_pb" to byteArrayOf(10, 28, 10, 22, 1, 2, 3),
            "debug_settings.preferences_pb" to byteArrayOf(1),
        ),
    )

    private fun read(text: String, engines: Map<String, String> = backup().searchEngines.orEmpty()): DejavuBackup {
        val read = BackupJson.read(text, "Workspace", 0L, engines)
        assertTrue(read is BackupRead.Found)
        return (read as BackupRead.Found).backup
    }

    @Test
    fun `everything a backup holds reads back the same`() {
        val original = backup()
        val restored = read(BackupJson.write(original), original.searchEngines.orEmpty())

        assertEquals(original.appVersion, restored.appVersion)
        assertEquals(original.createdAt, restored.createdAt)
        assertEquals(BackupKind.AUTO, restored.kind)
        assertEquals(original.state.workspaces.map { it.id to it.name }, restored.state.workspaces.map { it.id to it.name })
        assertEquals(original.state.pins.map { it.id to it.essential }, restored.state.pins.map { it.id to it.essential })
        assertEquals(original.state.assignments, restored.state.assignments)
        assertEquals(original.tabs, restored.tabs)
        assertEquals(original.containers, restored.containers)
        assertEquals(original.settings, restored.settings)
        assertTrue(restored.settings.getValue("fenix")["pref_key_open_tabs_count_like"] is Long)
        assertTrue(restored.settings.getValue("fenix")["ratio"] is Float)
        assertEquals(original.customActions, restored.customActions)
        assertEquals("Bearer secret", restored.customActions!!.first().headers.single().value)
        assertEquals(original.sync, restored.sync)
        assertEquals(original.geckoPrefs, restored.geckoPrefs)
        assertEquals(original.siteSettings!!.sites, restored.siteSettings!!.sites)
        assertEquals(original.siteSettings.gecko.map { it.toString() }, restored.siteSettings.gecko.map { it.toString() })
        assertEquals(original.searchEngines, restored.searchEngines)
        // The DataStore files of this install's state are never restored, even from a file that holds them.
        assertEquals(setOf("fenix_preferences.preferences_pb"), restored.dataStores!!.keys)
        assertTrue(
            original.dataStores!!.getValue("fenix_preferences.preferences_pb")
                .contentEquals(restored.dataStores.getValue("fenix_preferences.preferences_pb")),
        )
    }

    @Test
    fun `supported app icons round trip and changing the icon triggers a new backup`() {
        val original = BackupJson.toJson(backup())
        assertFalse(original.has("appIcon"))
        assertNull(read(original.toString()).appIcon)
        val fingerprints = DejavuAppIcon.choices.map { icon ->
            val saved = BackupJson.toJson(backup(appIcon = icon))
            assertEquals(icon, read(saved.toString()).appIcon)
            BackupJson.fingerprint(saved)
        }
        assertEquals(DejavuAppIcon.choices.size, fingerprints.distinct().size)
        assertNull(read(original.put("appIcon", "FUTURE").toString()).appIcon)
        assertNull(read(original.put("appIcon", "CLASSIC").toString()).appIcon)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.S_V2])
    fun `restore offers a different available launcher icon without applying it automatically`() {
        assertNull(backup().iconToOffer(testContext))
        assertNull(backup(appIcon = DejavuAppIcon.BLACK).iconToOffer(testContext))
        assertNull(backup(appIcon = DejavuAppIcon.CLASSIC).iconToOffer(testContext))
        val blue = backup(appIcon = DejavuAppIcon.BLUE)
        assertEquals(DejavuAppIcon.BLUE, blue.iconToOffer(testContext))
        assertFalse(restoreAppIcon(null, DejavuAppIcon.BLUE))
        assertEquals(DejavuAppIcon.BLACK, DejavuAppIcon.current(testContext))
    }

    @Test
    fun `the summary counts what restoring brings`() {
        val summary = backup().summary
        assertEquals(2, summary.workspaces)
        assertEquals(1, summary.pinnedTabs)
        assertEquals(1, summary.essentials)
        assertEquals(1, summary.containers)
        assertEquals(1, summary.tabs)
        assertEquals(9, summary.settings)
        assertEquals(2, summary.customActions)
        assertEquals(3, summary.geckoPrefs)
        assertEquals(2, summary.sitePermissions)
        assertEquals(1, summary.searchEngines)
    }

    @Test
    fun `files that are no backup are told apart`() {
        assertEquals(BackupRead.NotBackup, BackupJson.read("not json", "W", 0))
        assertEquals(BackupRead.NotBackup, BackupJson.read("{\"format\":\"other\"}", "W", 0))
        val json = JSONObject(BackupJson.write(backup()))
        assertEquals(BackupRead.TooNew, BackupJson.read(json.put("formatVersion", BackupJson.VERSION + 1).toString(), "W", 0))
        val noWorkspaces = JSONObject(BackupJson.write(backup())).apply { remove("workspaces") }
        assertEquals(BackupRead.NotBackup, BackupJson.read(noWorkspaces.toString(), "W", 0))
    }

    @Test
    fun `unreadable tabs leave the workspaces intact`() {
        val json = JSONObject(BackupJson.write(backup()))
        json.put("tabs", JSONObject())
        val restored = read(json.toString())
        assertEquals(emptyList<BackupTab>(), restored.tabs)
        assertEquals(2, restored.state.workspaces.size)
    }

    @Test
    fun `missing preferences preserve current values and empty maps request a reset`() {
        val json = BackupJson.toJson(backup()).apply {
            remove("settings")
            remove("geckoPrefs")
        }
        val missing = read(json.toString())
        assertTrue(missing.settings.isEmpty())
        assertNull(missing.geckoPrefs)

        json.put("settings", JSONObject().put("dejavu", JSONObject()))
        json.put("geckoPrefs", JSONObject())
        val empty = read(json.toString())
        assertTrue(empty.settings.getValue("dejavu").isEmpty())
        assertFalse(empty.settings.containsKey("fenix"))
        assertEquals(emptyMap<String, Any>(), empty.geckoPrefs)
    }

    @Test
    fun `one bad typed preference rejects the snapshot before any store can be cleared`() {
        val original = backup()
        fun rejected(edit: JSONObject.() -> Unit) {
            val json = BackupJson.toJson(original).apply(edit)
            val result = BackupJson.read(json.toString(), "Workspace", 0L, original.searchEngines.orEmpty())
            assertEquals(BackupRead.NotBackup, result)
        }

        rejected { put("settings", JSONArray()) }
        rejected { getJSONObject("settings").put("dejavu", JSONObject.NULL) }
        rejected { put("geckoPrefs", JSONArray()) }
        rejected { getJSONObject("geckoPrefs").put("unsupported", JSONObject().put("type", "long").put("value", 1)) }
        val invalid = listOf(
            JSONObject.NULL,
            JSONObject().put("type", "weird").put("value", "text"),
            JSONObject().put("type", "boolean"),
            JSONObject().put("type", "int").put("value", "nope"),
            JSONObject().put("type", "int").put("value", Int.MAX_VALUE + 1L),
            JSONObject().put("type", "long").put("value", 1.5),
            JSONObject().put("type", "float").put("value", Double.MAX_VALUE),
            JSONObject().put("type", "strings").put("value", JSONArray().put("ok").put(1)),
        )
        for (entry in invalid) {
            rejected { getJSONObject("settings").getJSONObject("dejavu").put("bad", entry) }
            rejected { put("geckoPrefs", JSONObject().put("bad", entry)) }
        }
    }

    @Test
    fun `search engines named in backup json are the only ones taken from the file`() {
        val restored = read(BackupJson.write(backup()), mapOf("ZW5naW5l.xml" to "<SearchPlugin/>", "other.xml" to "x"))
        assertEquals(setOf("ZW5naW5l.xml"), restored.searchEngines!!.keys)
    }

    @Test
    fun `rollback clears newer settings only for sections present in the backup`() {
        val stores = folder.newFolder("datastore")
        val desktop = File(stores, "fenix_preferences.preferences_pb").apply { writeText("desktop") }
        val preserved = listOf("debug_settings.preferences_pb", "future.pb", "unrelated").map { name ->
            File(stores, name).apply { writeText("keep") }
        }
        val large = File(stores, "listen_to_page_settings.preferences_pb")
        large.writeBytes(ByteArray(BackupStores.MAX_DATA_STORE_SIZE.toInt() + 1))
        val engines = folder.newFolder("search-engines")
        val engine = File(engines, "added.xml").apply { writeText("old") }
        val other = File(engines, "other.txt").apply { writeText("keep") }
        val json = BackupJson.toJson(backup()).apply {
            remove("dataStores")
            remove("searchEngines")
            remove("customActions")
        }
        val legacy = read(json.toString())
        assertNull(legacy.customActions)
        assertTrue(BackupSettingsFiles.restore(folder.root, legacy))
        assertTrue(desktop.exists())
        assertTrue(engine.exists())
        json.put("dataStores", JSONObject()).put("searchEngines", JSONArray()).put("customActions", JSONArray())
        val empty = read(json.toString())
        assertEquals(emptyList<CustomAction>(), empty.customActions)
        assertTrue(BackupSettingsFiles.restore(folder.root, empty))
        assertFalse(desktop.exists())
        assertFalse(engine.exists())
        assertTrue(large.exists())
        (preserved + other).forEach { assertEquals("keep", it.readText()) }
    }

    @Test
    fun `damaged sections cannot be mistaken for an empty snapshot`() = runBlocking {
        val json = BackupJson.toJson(backup())
        assertEquals(BackupRead.NotBackup, BackupJson.read(json.toString(), "W", 0))
        json.put("searchEngines", JSONArray())
        assertFalse(BackupSettingsFiles.valid(read(json.toString())))
        json.put("dataStores", JSONObject().put("fenix_preferences.preferences_pb", "!!!"))
        assertEquals(BackupRead.NotBackup, BackupJson.read(json.toString(), "W", 0))
        json.put("dataStores", JSONObject().put("../bad.pb", ""))
        assertEquals(BackupRead.NotBackup, BackupJson.read(json.toString(), "W", 0))
        json.put("dataStores", JSONObject()).put("customActions", JSONArray().put(JSONObject()))
        assertEquals(BackupRead.NotBackup, BackupJson.read(json.toString(), "W", 0))
        json.put("customActions", JSONArray()).put("searchEngines", JSONArray().put("added.xml"))
        assertFalse(BackupSettingsFiles.valid(read(json.toString(), mapOf("added.xml" to "<SearchPlugin>"))))
        assertTrue(BackupSettingsFiles.valid(read(json.toString(), mapOf("added.xml" to "<SearchPlugin/>"))))
    }

    @Test
    fun `the fingerprint follows settings, not tabs or the time`() {
        val base = BackupJson.fingerprint(BackupJson.toJson(backup()))
        val otherTabs = backup(
            createdAt = 1_800_000_000_000,
            tabs = emptyList(),
            state = state.copy(
                assignments = mapOf("t9" to "w1"),
                activeWorkspaceId = "w1",
                pins = state.pins.map { it.copy(tabId = null, title = "A page title", updatedAt = 99) },
            ),
        )
        assertEquals(base, BackupJson.fingerprint(BackupJson.toJson(otherTabs)))

        val renamed = backup(state = state.copy(workspaces = state.workspaces.map { it.copy(name = it.name + "!") }))
        assertNotEquals(base, BackupJson.fingerprint(BackupJson.toJson(renamed)))
        val pinNamed = backup(state = state.copy(pins = state.pins.map { it.copy(title = "Mine", staticLabel = true) }))
        assertNotEquals(base, BackupJson.fingerprint(BackupJson.toJson(pinNamed)))
        val otherSetting = backup(settings = mapOf("dejavu" to mapOf("bars_layout" to "top")))
        assertNotEquals(base, BackupJson.fingerprint(BackupJson.toJson(otherSetting)))
        val otherPref = backup(geckoPrefs = mapOf("javascript.enabled" to true))
        assertNotEquals(base, BackupJson.fingerprint(BackupJson.toJson(otherPref)))
    }

    @Test
    fun `the fingerprint does not depend on the order settings were read in`() {
        val forward = backup(settings = mapOf("dejavu" to linkedMapOf("a" to 1, "b" to 2)))
        val backward = backup(settings = mapOf("dejavu" to linkedMapOf("b" to 2, "a" to 1)))
        assertEquals(BackupJson.fingerprint(BackupJson.toJson(forward)), BackupJson.fingerprint(BackupJson.toJson(backward)))
    }

    @Test
    fun `a backup file holds backup json, the wallpapers and the search engines`() {
        val picture = folder.newFile("art.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val bytes = ByteArrayOutputStream().also { output ->
            BackupZip.write(output, "{\"x\":1}", mapOf("art.jpg" to picture), mapOf("ZW5n.xml" to "<x/>"))
        }.toByteArray()

        assertEquals("{\"x\":1}", BackupZip.readJson(ByteArrayInputStream(bytes)))
        assertEquals(mapOf("ZW5n.xml" to "<x/>"), BackupZip.readSearchEngines(ByteArrayInputStream(bytes)))
        val pictures = mutableMapOf<String, ByteArray>()
        BackupZip.readPictures(ByteArrayInputStream(bytes), setOf("art.jpg")) { name, input -> pictures[name] = input.readBytes() }
        assertEquals(listOf(1, 2, 3), pictures.getValue("art.jpg").map { it.toInt() })
    }

    @Test
    fun `entries with folders or odd names in them are never read`() {
        val bytes = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                listOf("backup.json", "wallpapers/../../evil.jpg", "wallpapers/a/b.jpg", "search-engines/../x.xml", "search-engines/.hidden")
                    .forEach { name ->
                        zip.putNextEntry(ZipEntry(name))
                        zip.write("{}".toByteArray())
                        zip.closeEntry()
                    }
            }
        }.toByteArray()
        assertEquals(emptyMap<String, String>(), BackupZip.readSearchEngines(ByteArrayInputStream(bytes)))
        val names = mutableListOf<String>()
        BackupZip.readPictures(ByteArrayInputStream(bytes), setOf("../../evil.jpg", "a/b.jpg")) { name, _ -> names += name }
        assertEquals(emptyList<String>(), names)
        assertTrue(BackupZip.isPlainName("art-gold-717297c3.jpg"))
        assertTrue(BackupZip.isPlainName("MDdhMjc5MDktYTM0NC00ZTM4LWIyYmMtMjA2MjhmMGU0MWQ5.xml"))
        listOf("../a", "a/b", ".hidden", "", "a..b").forEach { assertTrue(it, !BackupZip.isPlainName(it)) }
    }

    @Test
    fun `a picture larger than allowed is not kept`() {
        val target = File(folder.root, "big.jpg")
        val tooBig = object : java.io.InputStream() {
            var left = BackupZip.MAX_PICTURE_SIZE + 1
            override fun read(): Int = if (left-- > 0) 0 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len.toLong(), left).toInt()
                left -= n
                return n
            }
        }
        assertTrue(!BackupZip.copyTo(tooBig, target))
        assertTrue(!target.exists())
        assertNull(File(folder.root, "big.jpg.part").takeIf { it.exists() })
    }
}
