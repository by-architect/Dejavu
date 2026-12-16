/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ZenBackupArchiveTest {
    private val date = "2026-11-22T13:16:13.569Z"

    private fun tab(syncId: String, url: String, pinned: Boolean = true) = JSONObject()
        .put("zenSyncId", syncId)
        .put("pinned", pinned)
        .put("zenWorkspace", "{space}")
        .put("userContextId", 1)
        .put("index", 2)
        .put(
            "entries",
            JSONArray()
                .put(JSONObject().put("url", "https://old.example/").put("title", "Old").put("csp", "x".repeat(500)))
                .put(
                    JSONObject().put("url", url).put("title", "Now")
                        .put("children", JSONArray().put(JSONObject().put("url", "https://frame.example/"))),
                ),
        )
        .put("storage", JSONObject().put("https://site.example", JSONObject().put("key", "y".repeat(2000))))
        .put("formdata", JSONObject().put("id", JSONObject().put("q", "secret")))
        .put("image", "data:image/png;base64," + "z".repeat(300))
        .put(
            "_zenPinnedInitialState",
            JSONObject().put(
                "entry",
                JSONObject().put("url", url).put("title", "Pinned").put("triggeringPrincipal_base64", "p"),
            ),
        )

    private fun session(tabs: List<JSONObject>) = JSONObject()
        .put("version", JSONArray().put("sessionrestore").put(1))
        .put(
            "windows",
            JSONArray().put(
                JSONObject()
                    .put("spaces", JSONArray().put(JSONObject().put("uuid", "{space}").put("name", "Main")))
                    .put("folders", JSONArray())
                    .put("splitViewData", JSONArray())
                    .put("tabs", JSONArray(tabs))
                    .put("_closedTabs", JSONArray().put(JSONObject().put("state", tab("closed", "https://gone/")))),
            ),
        )
        .put("_closedWindows", JSONArray().put(JSONObject().put("tabs", JSONArray())))
        .put("cookies", JSONArray().put(JSONObject().put("name", "c")))

    private val containers = JSONObject().put(
        "identities",
        JSONArray()
            .put(JSONObject().put("userContextId", 1).put("name", "Work").put("icon", "briefcase").put("color", "orange"))
            .put(JSONObject().put("userContextId", 2_147_483_647).put("public", false).put("name", "hidden")),
    )

    private fun zip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun profileZip(current: JSONObject = session(listOf(tab("t1", "https://now.example/")))) = zip(
        listOf(
            "site_settings/permissions.sqlite" to Random(1).nextBytes(5_000),
            "sessionstore/sessionstore-backups/recovery.jsonlz4" to
                session(listOf(tab("older", "https://older.example/"))).toString().toByteArray(),
            "sessionstore/sessionstore.jsonlz4" to current.toString().toByteArray(),
            "addons/extensions/addon.xpi" to Random(2).nextBytes(20_000),
            "preferences/containers.json" to containers.toString().toByteArray(),
            "places/places.sqlite" to Random(3).nextBytes(8_000),
        ),
    )

    /**
     * A backup as Firefox's BackupService writes it: the page, then the MIME message in a comment, the zip in base64
     * in chunks of [chunkSize] bytes, each on a line of its own and padded on its own.
     */
    private fun archive(
        zip: ByteArray,
        encConfig: Any = JSONObject.NULL,
        chunkSize: Int = 1000,
        lineEnd: String = "\n",
    ): ByteArray {
        val boundary = "----=_Part_1795353378978_5y8j4ftf6v_7l2do4w216"
        val json = JSONObject()
            .put("version", 2)
            .put("encConfig", encConfig)
            .put("meta", JSONObject().put("date", date).put("appName", "zen").put("profileName", "Default Profile"))
        val text = StringBuilder()
        text.append("<!DOCTYPE html>\n<!-- Version: 1 -->\n<html><head><title>Restore Zen</title></head>\n")
        text.append("<body><p>Ünïcödé “page”</p></body></html>\n")
        text.append("<!-- Begin inline MIME --\n")
        text.append("Content-Type: multipart/mixed; boundary=\"$boundary\"\n\n")
        text.append("--$boundary\nContent-Type: application/json; charset=utf-8\n")
        text.append("Content-Disposition: attachment; filename=\"archive.json\"\nContent-Length: 1\n\n")
        text.append(json).append("\n")
        text.append("--$boundary\nContent-Type: application/octet-stream\n")
        text.append("Content-Disposition: attachment; filename=\"archive.zip\"\n")
        text.append("Content-Transfer-Encoding: base64\nContent-Length: 1\n\n")
        zip.toList().chunked(chunkSize).forEach { chunk ->
            text.append(Base64.getEncoder().encodeToString(chunk.toByteArray())).append("\n")
        }
        text.append("\n--$boundary\n---- End inline MIME -->\n")
        return text.toString().replace("\n", lineEnd).toByteArray()
    }

    private fun read(bytes: ByteArray) = ZenBackupArchive.read(bytes.inputStream())

    @Test
    fun `a backup of Zen gives the current session and the containers`() {
        val read = read(archive(profileZip()))

        assertTrue(read is ZenBackupArchive.Read.Found)
        read as ZenBackupArchive.Read.Found
        assertEquals(Instant.parse(date).toEpochMilli(), read.createdAt)
        val profile = ZenFiles.profileOf(read.files)!!
        assertEquals(listOf("t1"), profile.session.tabs.map { it.getString("zenSyncId") })
        assertEquals(listOf("Main"), profile.session.spaces.map { it.getString("name") })
        val containers = profile.containers!!
        assertEquals("Work", containers[1]!!.name)
        assertEquals(setOf(1), containers.keys)
    }

    @Test
    fun `lines ending in a carriage return and chunks of a MiB read the same`() {
        val read = read(archive(profileZip(), chunkSize = 1_048_576, lineEnd = "\r\n"))
        assertTrue(read is ZenBackupArchive.Read.Found)
        val profile = ZenFiles.profileOf((read as ZenBackupArchive.Read.Found).files)!!
        assertEquals(listOf("t1"), profile.session.tabs.map { it.getString("zenSyncId") })
    }

    @Test
    fun `Zen's own sidebar file counts before Firefox's session file`() {
        val sidebar = JSONObject()
            .put("spaces", JSONArray().put(JSONObject().put("uuid", "{space}").put("name", "Sidebar")))
            .put("tabs", JSONArray().put(tab("s1", "https://sidebar.example/")))
            .put("folders", JSONArray())
        val zip = zip(
            listOf(
                "sessionstore/sessionstore.jsonlz4" to session(listOf(tab("t1", "https://now.example/")))
                    .toString().toByteArray(),
                "zen-sessions.jsonlz4" to sidebar.toString().toByteArray(),
                "zen-sessions-backup/zen-sessions.jsonlz4" to sidebar.put("spaces", JSONArray()).toString()
                    .toByteArray(),
                "preferences/containers.json" to containers.toString().toByteArray(),
            ),
        )
        val read = read(archive(zip)) as ZenBackupArchive.Read.Found
        val profile = ZenFiles.profileOf(read.files)!!
        assertEquals(listOf("Sidebar"), profile.session.spaces.map { it.getString("name") })
    }

    @Test
    fun `a backup with a password is told apart`() {
        val read = read(archive(profileZip(), encConfig = JSONObject().put("wrappedSecrets", "abc")))
        assertEquals(ZenBackupArchive.Read.Encrypted, read)
    }

    @Test
    fun `other files and damaged backups are no backups`() {
        assertEquals(ZenBackupArchive.Read.NotBackup, read("<!DOCTYPE html><html></html>".toByteArray()))
        assertEquals(ZenBackupArchive.Read.NotBackup, read(Random(4).nextBytes(10_000)))
        val damaged = archive(profileZip()).toString(Charsets.UTF_8).replace("UEsDB", "!!!!!").toByteArray()
        assertEquals(ZenBackupArchive.Read.NotBackup, read(damaged))
        val noSession = archive(zip(listOf("preferences/containers.json" to containers.toString().toByteArray())))
        val found = read(noSession) as ZenBackupArchive.Read.Found
        assertNull(ZenFiles.profileOf(found.files))
    }

    @Test
    fun `backups are known by their names, which tell when they were made`() {
        val zen = "Zen BrowserBackup_Default Profile_e334c49c_20261122-161613.569.html"
        assertTrue(ZenBackupArchive.isBackupName(zen))
        assertTrue(ZenBackupArchive.isBackupName("FirefoxBackup_default-release_20250101-101010.html"))
        assertFalse(ZenBackupArchive.isBackupName("notes.html"))
        assertFalse(ZenBackupArchive.isBackupName("Zen BrowserBackup_Default Profile.zip"))
        assertEquals("20261122-161613.569", ZenBackupArchive.timeInName(zen))
        assertNull(ZenBackupArchive.timeInName("notes.html"))
    }

    @Test
    fun `a session file keeps only what bringing workspaces in reads`() {
        val root = ZenJson.readRoot(session(listOf(tab("t1", "https://now.example/"))).toString().toByteArray())!!

        assertEquals(setOf("windows"), root.keys().asSequence().toSet())
        val window = root.getJSONArray("windows").getJSONObject(0)
        assertEquals(setOf("spaces", "folders", "splitViewData", "tabs"), window.keys().asSequence().toSet())
        val tab = window.getJSONArray("tabs").getJSONObject(0)
        assertEquals(
            setOf("zenSyncId", "pinned", "zenWorkspace", "userContextId", "index", "entries", "_zenPinnedInitialState"),
            tab.keys().asSequence().toSet(),
        )
        assertEquals(true, tab.get("pinned"))
        assertEquals(2, (tab.get("index") as Number).toInt())
        val entries = tab.getJSONArray("entries")
        assertEquals(2, entries.length())
        assertEquals(setOf("url", "title"), entries.getJSONObject(1).keys().asSequence().toSet())
        assertEquals("https://now.example/", entries.getJSONObject(1).getString("url"))
        val pinned = tab.getJSONObject("_zenPinnedInitialState").getJSONObject("entry")
        assertEquals(setOf("url", "title"), pinned.keys().asSequence().toSet())
    }

    @Test
    fun `files with a byte order mark and plain files of a profile read too`() {
        val withMark = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + containers.toString().toByteArray()
        val read = ZenFiles.read(withMark)
        assertTrue(read is ZenFile.Containers)
        assertEquals("Work", (read as ZenFile.Containers).containers[1]!!.name)
        assertNull(ZenFiles.read("[1, 2]".toByteArray()))
        assertNull(ZenFiles.read("not json".toByteArray()))
    }
}
