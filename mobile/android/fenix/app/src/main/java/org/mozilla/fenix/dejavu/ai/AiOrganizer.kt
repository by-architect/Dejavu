/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.normalTabs
import mozilla.components.browser.state.state.createTab
import org.mozilla.fenix.dejavu.actions.ShareActionRunner
import org.mozilla.fenix.dejavu.actions.ShareTarget
import org.mozilla.fenix.dejavu.backup.AutoBackup
import org.mozilla.fenix.dejavu.backup.BackupContainer
import org.mozilla.fenix.dejavu.backup.BackupTab
import org.mozilla.fenix.dejavu.containers.DejavuContainerStorage
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.sync.DejavuSync
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.ext.components

internal class AiOrganizer(context: Context) {
    private val app = context.applicationContext
    private val store get() = app.components.core.store
    private val repository get() = WorkspaceRepository.get(app)
    private val storage get() = DejavuContainerStorage.get(app)
    private val history get() = AiHistory(File(app.noBackupFilesDir, "ai-history"))

    suspend fun entries() = withContext(Dispatchers.IO) { history.list() }

    suspend fun delete(entry: AiHistory.Entry) = withContext(Dispatchers.IO) { history.delete(entry) }

    private fun options(ids: Collection<String>) =
        aiOptions(DejavuSettings.get(app), app.components.settings, ids.toList())

    suspend fun context(): AiContext = withContext(Dispatchers.IO) {
        val (snapshot, options) = capture()
        AiContext(snapshot, options.mapValues { it.value.choices })
    }

    private suspend fun capture(): Pair<AiSnapshot, Map<String, AiOption>> {
        storage.load()
        val state = repository.state.value
        val editable = state.workspaces.filter { !it.locked && it.device == null }.map { it.id }.toSet()
        val containers = storage.records.value.orEmpty().filterNot { it.temporary }
            .map { BackupContainer(it.contextId, it.name, it.color, it.icon) }
        val containerIds = containers.mapTo(mutableSetOf()) { it.contextId }
        val browser = store.state
        check(browser.restoreComplete)
        val tabs = browser.normalTabs.mapNotNull { tab ->
            val url = tab.readerState.activeUrl ?: tab.content.url
            val workspace = state.workspaceOf(tab.id)
            if (workspace !in editable || webHost(url) == null ||
                tab.contextId?.let(storage::isTemporary) == true ||
                tab.contextId?.let { it !in containerIds } == true
            ) return@mapNotNull null
            BackupTab(tab.id, url, tab.content.title, tab.contextId, workspace, tab.lastAccess, tab.createdAt)
        }
        val options = options(editable)
        val selected = browser.selectedTabId?.takeIf { id -> tabs.any { it.id == id } }
        val snapshot = AiSnapshot(state, tabs, containers, options.mapValues { it.value.current }, selected)
        return snapshot to options
    }

    suspend fun apply(prompt: String, plan: AiPlan) = withContext(Dispatchers.IO) {
        DejavuSync.withWorkspaceEdits {
            AutoBackup.withAiBackup {
                history.run(prompt, plan.changes, plan.before, { capture().first }) {
                    withContext(NonCancellable) {
                        publish(plan.before, plan.after)
                        plan.draft?.let { openDraft(it) }
                    }
                }
            }
        }
    }

    private suspend fun openDraft(draft: WhatsAppDraft) = withContext(Dispatchers.Main) {
        val target = ShareTarget.WhatsApp.copy(recipient = draft.phone)
        check(ShareActionRunner.run(app, target, "WhatsApp", draft.links) == null)
    }

    suspend fun restore(entry: AiHistory.Entry) = withContext(Dispatchers.IO) {
        val saved = entry.read().before
        check(AutoBackup.backUpBeforeRestore(app))
        try {
            DejavuSync.withWorkspaceEdits {
                val current = capture().first
                publish(current, saved.forRestore(current))
                check(app.components.core.sessionStorage.save(store.state))
            }
        } finally {
            AutoBackup.resumeAfterFailedRestart()
        }
    }

    private suspend fun publish(before: AiSnapshot, after: AiSnapshot) {
        val choices = options(after.editable)
        val changes = after.settings.filter { (key, value) -> before.settings[key] != value }
        changes.forEach { (key, value) -> require(allowedOption(key, value, choices.getValue(key).choices)) }
        val kept = after.containers.map { it.contextId }.toSet()
        val removed = before.containers.filter { it.contextId !in kept }.map { it.contextId }.toSet()
        val source = before.tabs.associateBy { it.id }
        val desired = after.tabs.associateBy { it.id }
        val protected = store.state.tabs.filterNot { it.id in source }
        require(protected.none { it.id in desired || it.contextId in removed })
        require(after.state.workspaces.none { it.containerId in removed })
        require(after.state.pins.none { it.containerId in removed })
        require(after.tabs.none { it.contextId in removed })
        require(after.tabs.all { it.workspaceId in after.editable && webHost(it.url) != null })
        require(after.tabs.size == desired.size)
        require(after.state.workspaces.any { it.device == null })
        require(after.selected == null || after.selected in desired)
        val workspaceIds = after.state.workspaces.map { it.id }.toSet()
        require(after.state.pins.all { it.essential || it.workspaceId in workspaceIds })
        require(after.tabs.all { it.contextId == null || it.contextId in kept })
        check(repository.state.value == before.state)
        for (container in after.containers - before.containers.toSet()) {
            storage.saveContainer(container.contextId, container.name, container.color, container.icon)
        }
        withContext(Dispatchers.Main) {
            val closing = source.values.filter { old ->
                val new = desired[old.id]
                new == null || new.url != old.url || new.contextId != old.contextId
            }.map { it.id }
            val opening = after.tabs.filter { it.id !in source || it.id in closing }
            if (closing.isNotEmpty()) store.dispatch(TabListAction.RemoveTabsAction(closing)).join()
            opening.forEach { repository.expectTab(it.id) }
            if (opening.isNotEmpty()) {
                store.dispatch(
                    TabListAction.AddMultipleTabsAction(
                        opening.map {
                            createTab(
                                url = it.url,
                                id = it.id,
                                title = it.title,
                                contextId = it.contextId,
                                createdAt = it.createdAt,
                                lastAccess = it.lastAccess,
                            )
                        },
                    ),
                ).join()
            }
            repository.update { after.state to Unit }
            val order = store.state.normalTabs.map { it.id }.filter { it in desired }.toMutableList()
            check(order.toSet() == desired.keys)
            after.tabs.forEachIndexed { index, page ->
                if (order[index] != page.id) {
                    store.dispatch(TabListAction.MoveTabsAction(listOf(page.id), order[index], false)).join()
                    order.remove(page.id)
                    order.add(index, page.id)
                }
            }
            after.selected?.let {
                if (it != store.state.selectedTabId && it in desired) {
                    store.dispatch(TabListAction.SelectTabAction(it)).join()
                }
            }
            changes.forEach { (key, value) -> choices.getValue(key).change(value) }
        }
        for (record in storage.records.value.orEmpty().filter { it.contextId in removed }) {
            storage.removeContainer(record.state)
        }
        val actual = capture().first
        check(actual.state == after.state)
        check(actual.tabs.size == after.tabs.size)
        check(actual.tabs.zip(after.tabs).all { (live, planned) ->
            live.id == planned.id && live.workspaceId == planned.workspaceId && live.contextId == planned.contextId
        })
        check(after.selected == null || actual.selected == after.selected)
        check(actual.containers.toSet() == after.containers.toSet())
        check(changes.all { (key, value) -> actual.settings[key] == value })
    }
}

// Restore only the organizer's part of the browser. Locked, device, private and temporary tabs stay put.
internal fun AiSnapshot.forRestore(current: AiSnapshot): AiSnapshot {
    val protected = current.state.workspaces.filter { it.id !in current.editable }
    val blocked = protected.map { it.id }.toSet()
    require(editable.none { it in blocked })
    require(state.workspaces.none { it.id !in editable && it.id in current.editable })
    val kept = protected.associateBy { it.id }
    val spaces = state.workspaces.mapNotNull { if (it.id in editable) it else kept[it.id] } +
        protected.filter { currentSpace -> state.workspaces.none { it.id == currentSpace.id } }
    val ours = tabs.map { it.id }.toSet()
    val live = current.tabs.map { it.id }.toSet()
    val other = current.state.assignments.keys - live
    require(ours.intersect(other).isEmpty())
    val shown = state.activeWorkspaceId.takeIf { it in editable || it in blocked } ?: spaces.first().id
    val protectedPins = current.state.pins - current.visiblePins.toSet()
    val visible = visiblePins.toSet()
    val retained = protectedPins.associateBy { it.id }
    require(visible.none { it.id in retained })
    val pins = state.pins.mapNotNull { if (it in visible) it else retained[it.id] } +
        protectedPins.filter { currentPin -> state.pins.none { it.id == currentPin.id } }
    require(pins.distinctBy { it.id }.size == pins.size)
    val assignments = current.state.assignments.filterKeys { it in other }.mapValues { (_, id) ->
        if (id in blocked || id in editable) id else editable.first()
    } + tabs.associate { it.id to it.workspaceId }
    val ownPins = visiblePins.map { it.id }.toSet()
    val otherPins = retained.keys
    val restored = state.copy(
        workspaces = spaces,
        activeWorkspaceId = shown,
        pins = pins,
        assignments = assignments,
        starters = state.starters.intersect(editable + ownPins) + current.state.starters.intersect(blocked + otherPins),
        pinnedSplits = state.pinnedSplits.filter { it.pinIds.all(ownPins::contains) } +
            current.state.pinnedSplits.filter { it.pinIds.all(otherPins::contains) },
        splits = state.splits.filter { it.tabIds.all(ours::contains) } +
            current.state.splits.filter { it.tabIds.all(other::contains) },
        tabTitles = state.tabTitles.filterKeys(ours::contains) + current.state.tabTitles.filterKeys(other::contains),
        tabSyncIds = state.tabSyncIds.filterKeys(ours::contains) + current.state.tabSyncIds.filterKeys(other::contains),
        openedByPages = state.openedByPages.intersect(ours) + current.state.openedByPages.intersect(other),
    )
    return copy(state = restored)
}
