/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import java.io.File
import kotlinx.coroutines.runBlocking
import mozilla.components.support.test.robolectric.testContext
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.backup.BackupTab
import org.mozilla.fenix.dejavu.workspaces.PinKind
import org.mozilla.fenix.dejavu.workspaces.PinnedItem
import org.mozilla.fenix.dejavu.workspaces.SyncedDevice
import org.mozilla.fenix.dejavu.workspaces.Workspace
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AiOrganizerTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 1_800_000_000_000L
    private val pages = listOf("Shop", "Books", "Trip").mapIndexed { index, title ->
        BackupTab(
            "id-$index", "https://store.example/account?token=hidden", title, null, "home",
            lastAccess = now - 31 * 86_400_000L, createdAt = 1,
        )
    }
    private val state = WorkspaceState(
        listOf(Workspace("home", "Home", createdAt = 1, updatedAt = 1)),
        emptyList(),
        "home",
        pages.associate { it.id to it.workspaceId },
    )
    private val before = AiSnapshot(state, pages, emptyList(), mapOf("animations" to "true"), "id-2")
    private val choices = mapOf("animations" to listOf("true", "false"))
    private fun preview(json: String, snapshot: AiSnapshot = before) =
        AiPreview(AiContext(snapshot, choices, now), testContext::getString).plan(JSONArray(json))

    @Test
    fun `one multi-step request creates one verified checkpoint before any change`() = runBlocking {
        val plan = requireNotNull(
            preview(
                """[
                    {"op":"createContainer","name":"Stores","as":"stores"},
                    {"op":"createWorkspace","name":"Weekend","container":"stores","as":"weekend"},
                    {"op":"createFolder","workspace":"weekend","name":"Shopping","tabs":["t0","t1"]},
                    {"op":"open","workspace":"weekend","url":"https://example.com"},
                    {"op":"setting","key":"animations","value":false},
                    {"op":"close","tabs":["t2"]}
                ]""",
            ),
        )
        val history = AiHistory(folder.newFolder())
        var browser = before
        history.run("Sort shopping", plan.changes, before, { browser }) {
            val entry = history.list().single()
            assertFalse(entry.completed)
            assertEquals(before, entry.read().before)
            browser = plan.after
        }
        assertEquals(1, browser.containers.size)
        assertEquals("false", browser.settings["animations"])
        val shopping = browser.state.pins.single { it.isFolder }
        assertEquals("Shopping", shopping.title)
        assertEquals(2, browser.state.pins.count { it.parentId == shopping.id })
        assertEquals("Weekend", browser.state.activeWorkspace?.name)
        assertTrue(browser.tabs.all { it.workspaceId == browser.state.activeWorkspaceId })
        val entry = history.list().single()
        assertTrue(entry.completed)
        val saved = entry.read()
        assertEquals("Sort shopping", saved.prompt)
        assertTrue("Shopping" in saved.changes && "Trip" in saved.changes)
        assertEquals(before, saved.before.forRestore(browser))
    }

    @Test
    fun `empty folder proposals accept explicit empty lists without changing any tabs`() {
        val plan = requireNotNull(
            preview(
                """[{"op":"createFolder","workspace":"w0","name":"Travel","tabs":[],"items":[]}]""",
            ),
        )
        assertTrue(before.state.pins.isEmpty())
        assertEquals(before.tabs, plan.after.tabs)
        assertEquals("Travel", plan.after.state.pins.single().title)
        assertTrue(plan.after.state.pins.single().isFolder)
        assertEquals(before, plan.before.forRestore(plan.after))
    }

    @Test
    fun `grouping tabs across workspaces requires only one folder action`() {
        val work = Workspace("work", "Work", createdAt = 1, updatedAt = 1)
        val snapshot = before.copy(state = state.copy(workspaces = state.workspaces + work))
        val plan = requireNotNull(
            preview(
                """[{"op":"createFolder","workspace":"w1","name":"Shopping","tabs":["t0","t2"],"items":[]}]""",
                snapshot,
            ),
        )
        val folder = plan.after.state.pins.single { it.isFolder }
        assertEquals("work", folder.workspaceId)
        assertEquals(2, plan.after.state.pins.count { it.parentId == folder.id })
        assertEquals(listOf("work", "home", "work"), plan.after.tabs.map { it.workspaceId })
        assertEquals(snapshot, snapshot.forRestore(plan.after))
    }

    @Test
    fun `failed or lossy writes cannot reach the publisher`() = runBlocking {
        var published = false
        val failed = AiHistory(folder.newFile())
        assertTrue(runCatching { failed.run("test", "change", before, { before }) { published = true } }.isFailure)
        val history = AiHistory(folder.newFolder())
        val lossy = before.copy(tabs = listOf(pages.first().copy(url = "moz-extension://not-saved")))
        assertTrue(runCatching { history.run("test", "change", lossy, { lossy }) { published = true } }.isFailure)
        assertFalse(published)
        assertTrue(history.list().isEmpty())
    }

    @Test
    fun `damaged backup sections cannot become an empty browser during restore`() {
        for (key in listOf("assignments", "workspaces", "pins", "active", "splits", "pinnedSplits")) {
            val data = before.json(now)
            data.getJSONObject("workspaces").remove(key)
            assertTrue(key, runCatching { AiSnapshot.read(data) }.isFailure)
        }
    }

    @Test
    fun `a stale proposal is rejected even when the state changed during backup`() = runBlocking {
        val history = AiHistory(folder.newFolder())
        var published = false
        var checks = 0
        val attempt = runCatching {
            history.run("test", "change", before, {
                if (++checks == 1) before else before.copy(selected = "id-1")
            }) { published = true }
        }
        assertTrue(attempt.isFailure)
        assertFalse(published)
        assertTrue(history.list().isEmpty())
    }

    @Test
    fun `an interrupted publisher leaves an honest recovery record`() = runBlocking {
        val history = AiHistory(folder.newFolder())
        val attempt = runCatching { history.run("request", "changes", before, { before }) { error("interrupted") } }
        assertTrue(attempt.isFailure)
        val entry = history.list().single()
        assertFalse(entry.completed)
        assertEquals(before, entry.read().before)
    }

    @Test
    fun `only ten independent entries survive rapid identical changes`() = runBlocking {
        val directory = folder.newFolder()
        val unrelated = File(directory, "dejavu-auto-2026-12-22-010000.zip").also { it.writeText("keep") }
        val history = AiHistory(directory)
        repeat(12) { history.run("prompt $it", "change", before, { before }) {} }
        assertEquals((11 downTo 2).map { "prompt $it" }, history.list().map { it.read().prompt })
        assertTrue(unrelated.exists())
    }

    @Test
    fun `deleting a saved request keeps the other backups and refuses unrelated files`() = runBlocking {
        val history = AiHistory(folder.newFolder())
        history.run("first", "a", before, { before }) {}
        history.run("second", "b", before, { before }) {}
        val latest = history.list().first()
        assertTrue(history.delete(latest))
        assertFalse(history.delete(latest))
        val unrelated = folder.newFile("123.done")
        assertFalse(history.delete(AiHistory.Entry(unrelated)))
        assertTrue(unrelated.exists())
        assertEquals("first", history.list().single().read().prompt)
    }

    @Test
    fun `restoring keeps newer locked and remote content and its assignments`() {
        val locked = Workspace("hidden", "Hidden", createdAt = 1, updatedAt = 1, locked = true)
        val remote = locked.copy(id = "remote", locked = false, device = SyncedDevice.PHONE)
        val hidden = PinnedItem("pin", locked.id, null, PinKind.TAB, "Old label", createdAt = 1, updatedAt = 1)
        val saved = before.copy(state = state.copy(workspaces = state.workspaces + locked, pins = listOf(hidden)))
        val changed = saved.copy(
            state = saved.state.copy(
                workspaces = listOf(state.workspaces.first().copy(name = "Edited"), locked.copy(name = "New"), remote),
                assignments = state.assignments + mapOf("local" to locked.id, "phone" to remote.id),
                pins = listOf(hidden.copy(title = "New label")),
                tabTitles = mapOf("local" to "Keep this title"),
            ),
        )
        val restored = saved.forRestore(changed)
        assertEquals(listOf("Home", "New", "Hidden"), restored.state.workspaces.map { it.name })
        assertEquals(changed.state.pins, restored.state.pins)
        assertEquals(changed.state.assignments, restored.state.assignments)
        assertEquals(changed.state.tabTitles, restored.state.tabTitles)
        val nowLocked = before.copy(state = state.copy(workspaces = listOf(state.workspaces.first().copy(locked = true))))
        assertTrue(runCatching { before.forRestore(nowLocked) }.isFailure)
    }

    @Test
    fun `actions cannot reference a deleted container through its old alias`() {
        val actions = """[
            {"op":"createContainer","name":"Travel","as":"travel"},
            {"op":"deleteContainer","container":"travel"},
            {"op":"open","workspace":"w0","url":"https://example.com","container":"travel"}
        ]"""
        assertTrue(runCatching { preview(actions) }.isFailure)
    }

    @Test
    fun `stale tab cleanup protects selected pinned recently created and undated tabs`() {
        val dates = pages + pages[0].copy(id = "new", createdAt = now, lastAccess = 0) +
            pages[0].copy(id = "unknown", createdAt = 0, lastAccess = 0)
        val pinned = requireNotNull(preview("""[{"op":"pin","tabs":["t1"]}]""", before.copy(tabs = dates))).after
        val plan = requireNotNull(preview("""[{"op":"closeUnused","days":30}]""", pinned))
        assertEquals(listOf("id-1", "id-2", "new", "unknown"), plan.after.tabs.map { it.id })
        assertEquals(pinned.tabs, plan.before.tabs)
    }

    @Test
    fun `private addresses and locked or device workspaces never enter the request`() {
        val locked = Workspace("secret", "Protected", createdAt = 0, updatedAt = 0, locked = true)
        val hidden = PinnedItem("pin", "secret", null, PinKind.TAB, "Hidden pin", createdAt = 1, updatedAt = 1)
        val other = locked.copy(id = "other", name = "Remote", locked = false, device = SyncedDevice.PHONE)
        val source = before.copy(
            state = state.copy(workspaces = state.workspaces + locked + other, pins = listOf(hidden)),
            tabs = pages.map { it.copy(title = it.url) },
        )
        val request = AiContext(source, choices, now).data().toString()
        assertTrue("store.example" in request)
        listOf("Protected", "Remote", "secret", "Hidden pin", "account", "token", "id-0").forEach {
            assertFalse(it, it in request)
        }
        assertTrue(runCatching { preview("""[{"op":"deleteWorkspace","workspace":"secret"}]""", source) }.isFailure)
    }

    @Test
    fun `a later invalid instruction rejects the entire preview`() {
        for (invalid in listOf(
            """{"op":"setting","key":"animations","value":"bad"}""",
            """{"op":"setting","key":"passwords","value":true}""",
            """{"op":"disableBackup"}""",
            """{"op":"closeUnused","days":1,"except":"shopping"}""",
            """{"op":"close","tabs":["t99"]}""",
            """{"op":"close","tabs":[]}""",
            """{"op":"move","workspace":"w0","tabs":[]}""",
            """{"op":"createFolder","workspace":"w0","name":"Test","items":["p99"]}""",
            """{"op":"createWorkspace","name":"Reading","container":"w0"}""",
            """{"op":"open","workspace":"w0","url":"javascript:alert(1)"}""",
            """{"op":"deleteWorkspace","workspace":"w0"}""",
        )) {
            val request = """[{"op":"createContainer","name":"Test"},$invalid]"""
            assertTrue(invalid, runCatching { preview(request) }.isFailure)
            assertTrue(before.containers.isEmpty())
        }
        assertNull(preview("[]"))
    }

    @Test
    fun `moving and splitting tabs and changing a container can be undone together`() {
        val actions = """[
            {"op":"createContainer","name":"Travel","as":"travel"},
            {"op":"split","tabs":["t0","t1"],"orientation":"side_by_side"},
            {"op":"changeContainer","tabs":["t0"],"container":"travel"},
            {"op":"renameTab","tab":"t0","name":"Ticket"},
            {"op":"reorderTabs","tabs":["t2"],"before":"t0"}
        ]"""
        val after = requireNotNull(preview(actions)).after
        assertEquals("id-2", after.tabs.first().id)
        assertEquals("Ticket", after.state.tabTitles[after.tabs[1].id])
        assertEquals(after.tabs[1].contextId, after.containers.single().contextId)
        assertEquals(after.tabs[1].id, after.state.splits.single().tabIds.first())
        assertEquals(before, before.forRestore(after))
    }

    @Test
    fun `WhatsApp proposals use real tab links and require an explicit send in WhatsApp`() {
        val plan = requireNotNull(preview("""[{"op":"whatsapp","tabs":["t2","t0"]}]"""))
        assertEquals(before, plan.after)
        assertEquals(listOf("Trip", "Shop"), plan.draft?.links?.map { it.second })
        assertNull(plan.draft?.phone)
    }

    @Test
    fun `pins can be reordered inside a folder and restored in their original order`() {
        val grouped = requireNotNull(
            preview("""[{"op":"createFolder","name":"Reading","workspace":"w0","tabs":["t0","t1"]}]"""),
        ).after
        val reordered = requireNotNull(
            preview("""[{"op":"reorderItems","items":["p2"],"before":"p1"}]""", grouped),
        ).after
        assertEquals(listOf("Reading", "Books", "Shop"), reordered.state.pins.map { it.title })
        assertEquals(grouped, grouped.forRestore(reordered))
        val bad = """[{"op":"reorderItems","items":["p1"],"before":"p0"}]"""
        assertTrue(runCatching { preview(bad, grouped) }.isFailure)
    }

    @Test
    fun `duplicate cleanup uses full local addresses and keeps selected and pinned copies`() {
        val extra = pages[0].copy(id = "other", url = "https://store.example/other")
        val pinned = requireNotNull(preview("""[{"op":"pin","tabs":["t1"]}]""", before.copy(tabs = pages + extra))).after
        val plan = requireNotNull(preview("""[{"op":"closeDuplicates"}]""", pinned))
        assertEquals(listOf("id-1", "id-2", "other"), plan.after.tabs.map { it.id })
    }

    @Test
    fun `workspace gradients round trip in the backup and refuse malformed colors`() {
        val actions = """[{"op":"editWorkspace","workspace":"w0","colors":"#012abc,#FF8000"}]"""
        val edited = requireNotNull(preview(actions)).after
        assertEquals("#012abc,#ff8000", edited.state.activeWorkspace?.theme?.colors.orEmpty().colorCodes())
        assertEquals(edited, AiSnapshot.read(edited.json(now)))
        assertEquals(before, before.forRestore(edited))
        for (bad in listOf("red", "123456", "#123456,#zzzzzz", "#101010,#202020,#303030,#404040")) {
            assertTrue(runCatching { parseColors(bad) }.isFailure)
        }
        assertFalse(allowedOption("fullScreenButtonHeight", "NaN", emptyList()))
        assertFalse(allowedOption("fullScreenButtonHeight", "1.1", emptyList()))
        assertTrue(allowedOption("fullScreenButtonHeight", "0.8", emptyList()))
    }

    @Test
    fun `button options respect app limits and cannot run custom actions`() {
        val choices = listOf("close", "pin", "unpin", "duplicate")
        assertTrue(allowedOption("buttons.pinned_rows", "close,duplicate", choices))
        assertFalse(allowedOption("buttons.pinned_rows", "close,pin,unpin,duplicate", choices))
        assertFalse(allowedOption("buttons.pinned_rows", "close,close", choices))
        assertFalse(allowedOption("buttons.actions", "custom:secret", choices))
        assertTrue(allowedOption("buttons.address", "default", choices))
    }
}
