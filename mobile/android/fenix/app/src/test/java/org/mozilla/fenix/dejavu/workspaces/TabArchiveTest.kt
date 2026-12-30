/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.workspaces

import io.mockk.every
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import mozilla.components.browser.state.state.ReaderState
import mozilla.components.browser.state.state.recover.RecoverableTab
import mozilla.components.browser.state.state.recover.TabState
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.containers.DejavuContainerStorage
import org.mozilla.fenix.dejavu.dejavuKeepsTab
import org.mozilla.fenix.dejavu.onTabsAutoClosed
import org.mozilla.fenix.dejavu.sync.DejavuSync
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.utils.Settings
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TabArchiveTest {
    private val repository = WorkspaceRepository.get(testContext)
    private val settings = Settings(testContext)
    private val today = LocalDate.of(2026, 12, 29).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val home = Workspace("home", "Home", createdAt = 0, updatedAt = 0)
    private val work = home.copy(id = "work", name = "Work")

    @Before
    fun setUp() {
        every { testContext.components.settings } returns settings
        repository.update {
            WorkspaceState(listOf(home, work), emptyList(), home.id, emptyMap()) to Unit
        }
    }

    private fun tab(id: String) = TabState(id = id, url = "https://$id.example/", title = id)

    @Test
    fun `auto-close keeps pinned tabs and essentials and forgets other tabs for sync with archiving off by default`() =
        runTest {
            assertFalse(settings.archiveAutoClosedTabs)
            repository.pinTabs(listOf(PinSource("pin", "https://p.example", "Pin", null)))
            repository.addToEssentials(
                listOf(PinSource("essential", "https://e.example", "Essential", null)),
                emptySet(),
                false,
            )
            repository.update { it.copy(tabSyncIds = mapOf("other" to "synced")) to Unit }
            val keeps = dejavuKeepsTab(testContext)
            val closed =
                listOf(tab("pin"), tab("essential"), tab("other")).filterNot { keeps(RecoverableTab(null, it)) }
            assertEquals(listOf(tab("other")), closed)

            onTabsAutoClosed(testContext, closed)

            assertEquals(2, repository.state.value.pins.size)
            assertTrue("synced" in DejavuSync.forgottenTabs(testContext))
        }

    @Test
    fun `more than ten tabs survive cleanup and a restart as closed pins in their original workspaces`() = runTest {
        settings.archiveAutoClosedTabs = true
        val tabs = (1..12).map { tab("tab$it") }
        val page =
            tab("report")
                .copy(
                    contextId = "office",
                    url = "about:reader",
                    readerState = ReaderState(activeUrl = "https://example.org/report"),
                )
        repository.assignTab(page.id, work.id)
        repository.renameTab(page.id, "Forecast")

        onTabsAutoClosed(testContext, tabs + page, today)
        repository.syncWithTabs(emptySet(), restoreComplete = true)

        val state = repository.state.value
        assertEquals(state, WorkspaceSerializer.read(WorkspaceSerializer.write(state), "Home", today))
        val root = state.children(home.id, null).single()
        assertTrue(root.collapsed)
        assertEquals(testContext.getString(R.string.dejavu_archived_tabs), root.title)
        val folder = state.children(home.id, root.id).single()
        assertTrue(TabArchive(testContext, today).path.endsWith(folder.title))
        assertEquals(tabs.map { it.url }, state.children(home.id, folder.id).map { it.url })
        val report = state.pins.single { it.workspaceId == work.id && !it.isFolder }
        assertNull(report.tabId)
        assertNotEquals(page.id, report.id)
        assertEquals("https://example.org/report", report.url)
        assertEquals("office", report.containerId)
        assertTrue(report.staticLabel)
        assertEquals("Forecast", report.title)
        repository.attachPinned(report.id, "reopened")
        assertEquals(work.id, repository.state.value.workspaceOf("reopened"))
    }

    @Test
    fun `same-day closes share a folder across restarts and later days come first`() = runTest {
        settings.archiveAutoClosedTabs = true
        val first = tab("a")
        onTabsAutoClosed(testContext, listOf(first), today)
        val root = repository.state.value.children(home.id, null).single()
        val day = repository.state.value.children(home.id, root.id).single()
        repository.renameFolder(root.id, "Saved")
        repository.update { WorkspaceSerializer.read(WorkspaceSerializer.write(it), "Home", today) to Unit }
        onTabsAutoClosed(testContext, listOf(first, tab("b")), today + 1)
        onTabsAutoClosed(testContext, listOf(tab("c")), today + Settings.ONE_DAY_MS)

        val state = repository.state.value
        assertEquals("Saved", state.children(home.id, null).single().title)
        val days = state.children(home.id, root.id)
        assertEquals(2, days.size)
        assertEquals(day.id, days.last().id)
        assertNotEquals(day.title, days.first().title)
        assertEquals(listOf("a", "b"), state.children(home.id, day.id).map { it.title })
        assertEquals("c", state.children(home.id, days.first().id).single().title)
    }

    @Test
    fun `private and temporary tabs, empty pages and workspaces that do not allow archives leave no folders`() =
        runTest {
            settings.archiveAutoClosedTabs = true
            repository.update {
                it.copy(
                    workspaces =
                        listOf(
                            home,
                            work.copy(savesHistory = false),
                            home.copy(id = "pc", device = SyncedDevice.DESKTOP),
                        ),
                    assignments = mapOf("hidden" to work.id, "remote" to "pc"),
                ) to Unit
            }
            DejavuContainerStorage.get(testContext).markTemporary("temporary")

            onTabsAutoClosed(
                testContext,
                listOf(
                    tab("private").copy(private = true),
                    tab("short").copy(contextId = "temporary"),
                    tab("empty").copy(url = "about:blank"),
                    tab("hidden"),
                    tab("remote"),
                ),
            )

            assertTrue(repository.state.value.pins.isEmpty())
        }
}
