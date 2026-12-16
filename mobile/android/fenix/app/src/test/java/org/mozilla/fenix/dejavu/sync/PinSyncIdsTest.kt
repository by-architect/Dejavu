/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.sync

import android.content.Context
import mozilla.components.support.test.robolectric.testContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.workspaces.PinSource
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.robolectric.RobolectricTestRunner

/** The ids tabs pinned or unpinned here sync under, which decide whether Zen changes a tab in place (#307). */
@RunWith(RobolectricTestRunner::class)
class PinSyncIdsTest {
    private val url = "https://news.example/"
    private val title = "News"
    private val source = PinSource(TAB, url, title, containerId = null)
    private val open = listOf(LocalTab(TAB, url, title, contextId = null, awake = true))

    @After
    fun keepIds() {
        WorkspaceRepository.renewsSyncIds = { false }
    }

    private fun newRepository(): WorkspaceRepository =
        WorkspaceRepository::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }
            .newInstance(testContext)

    private fun projection(repository: WorkspaceRepository, server: Map<String, SpacesRecord> = emptyMap()) =
        SpacesProjector(
            LocalSpaces(repository.state.value, emptyList(), normalTabs = true, tabs = open),
            server,
            seen = mapOf(TAB to open.single().fingerprint),
        ).project()

    /** A repository with tab [TAB] open in its workspace, and the server holding that tab as it was synced. */
    private fun syncedTab(): Pair<WorkspaceRepository, Map<String, SpacesRecord>> {
        val repository = newRepository()
        repository.assignTab(TAB, repository.state.value.activeWorkspaceId)
        return repository to projection(repository).records
    }

    private fun changes(repository: WorkspaceRepository, server: Map<String, SpacesRecord>) =
        projection(repository, server).changesAgainst(server).associateBy { it.id }

    @Test
    fun `a tab pinned here takes over the id it synced under`() {
        val (repository, server) = syncedTab()

        repository.pinTabs(listOf(source))

        assertEquals(TAB, repository.state.value.pinOf(TAB)!!.id)
        assertEquals(true, changes(repository, server).getValue(TAB).data?.opt("pinned"))
    }

    @Test
    fun `while unpinned tabs sync with Zen, a tab pinned here is a new pinned tab there and its old tab closes`() {
        WorkspaceRepository.renewsSyncIds = { true }
        val (repository, server) = syncedTab()

        repository.pinTabs(listOf(source))

        val pin = repository.state.value.pinOf(TAB)!!
        assertNotEquals(TAB, pin.id)
        val changes = changes(repository, server)
        assertTrue(changes.getValue(TAB).deleted)
        assertEquals(true, changes.getValue(pin.id).data?.opt("pinned"))
    }

    @Test
    fun `essentials take over the id their tab synced under, as Zen changes those in place`() {
        WorkspaceRepository.renewsSyncIds = { true }
        val (repository, _) = syncedTab()

        repository.addToEssentials(listOf(source), emptySet(), perContainer = false)

        assertEquals(TAB, repository.state.value.pinOf(TAB)!!.id)
    }

    @Test
    fun `a tab unpinned here syncs under the pin's id`() {
        val (repository, _) = syncedTab()
        repository.pinTabs(listOf(source))
        val pin = repository.state.value.pinOf(TAB)!!

        repository.unpin(setOf(pin.id))

        assertEquals(pin.id, repository.state.value.syncIdOf(TAB))
    }

    @Test
    fun `while unpinned tabs sync with Zen, a tab unpinned here is a new tab there and the pinned one closes`() {
        WorkspaceRepository.renewsSyncIds = { true }
        val (repository, _) = syncedTab()
        repository.pinTabs(listOf(source))
        val pin = repository.state.value.pinOf(TAB)!!
        val server = projection(repository).records

        repository.unpin(setOf(pin.id))

        val syncId = repository.state.value.syncIdOf(TAB)
        assertNotEquals(pin.id, syncId)
        val changes = changes(repository, server)
        assertTrue(changes.getValue(pin.id).deleted)
        assertEquals(false, changes.getValue(syncId).data?.opt("pinned"))
    }

    private companion object {
        const val TAB = "tab-1"
    }
}
