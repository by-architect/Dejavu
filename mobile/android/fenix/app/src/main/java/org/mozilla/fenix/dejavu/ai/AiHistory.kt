/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.mozilla.fenix.BuildConfig
import org.mozilla.fenix.dejavu.backup.BackupContainer
import org.mozilla.fenix.dejavu.backup.BackupJson
import org.mozilla.fenix.dejavu.backup.BackupKind
import org.mozilla.fenix.dejavu.backup.BackupRead
import org.mozilla.fenix.dejavu.backup.BackupTab
import org.mozilla.fenix.dejavu.backup.BackupZip
import org.mozilla.fenix.dejavu.backup.DejavuBackup
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState

internal data class AiSnapshot(
    val state: WorkspaceState,
    val tabs: List<BackupTab>,
    val containers: List<BackupContainer>,
    val settings: Map<String, String>,
    val selected: String?,
) {
    val editable = state.workspaces.filter { it.device == null && !it.locked }.map { it.id }.toSet()
    private val tabIds = tabs.map { it.id }.toSet()
    private val containerIds = containers.map { it.contextId }.toSet()
    val visiblePins = state.pins.filter { pin ->
        (if (pin.essential) pin.workspaceId == null else pin.workspaceId in editable) &&
            (pin.tabId == null || pin.tabId in tabIds) &&
            (pin.url == null || webHost(pin.url) != null) &&
            (pin.containerId == null || pin.containerId in containerIds)
    }

    fun json(time: Long): JSONObject = BackupJson.toJson(
        DejavuBackup(
            appVersion = BuildConfig.VERSION_NAME,
            createdAt = time,
            state = state,
            tabs = tabs,
            containers = containers,
            wallpapers = emptyMap(),
            settings = mapOf("options" to settings),
            customActions = null,
            sync = null,
            kind = BackupKind.AI,
        ),
    ).put("aiVersion", 1).putOpt("selected", selected)

    companion object {
        fun read(json: JSONObject): AiSnapshot {
            val backup = (BackupJson.read(json.toString(), "", 0) as BackupRead.Found).backup
            require(backup.kind == BackupKind.AI && json.getInt("aiVersion") == 1)
            val state = json.getJSONObject("workspaces")
            require(backup.state.workspaces.size == state.getJSONArray("workspaces").length())
            require(backup.state.pins.size == state.getJSONArray("pins").length())
            require(backup.state.activeWorkspaceId == state.getString("active"))
            require(backup.state.assignments.size == state.getJSONObject("assignments").length())
            require(backup.state.splits.size == state.getJSONArray("splits").length())
            require(backup.state.pinnedSplits.size == state.getJSONArray("pinnedSplits").length())
            require(backup.tabs.size == json.getJSONArray("tabs").length())
            require(backup.containers.size == json.getJSONArray("containers").length())
            return AiSnapshot(
                backup.state,
                backup.tabs,
                backup.containers,
                backup.settings.getValue("options").mapValues { it.value as String },
                json.opt("selected") as? String,
            )
        }
    }
}

internal data class AiRecord(val time: Long, val prompt: String, val changes: String, val before: AiSnapshot)

internal class AiHistory(private val directory: File) {
    data class Entry(val file: File) {
        val time: Long get() = file.nameWithoutExtension.toLong()
        val completed: Boolean get() = file.extension == "done"

        suspend fun read(): AiRecord = withContext(Dispatchers.IO) {
            require(file.length() in 1L..BackupZip.MAX_JSON_SIZE)
            val doc = JSONObject(file.readText())
            require(doc.getLong("createdAt") == time)
            AiRecord(time, doc.getString("prompt"), doc.getString("changes"), AiSnapshot.read(doc))
        }
    }

    suspend fun list(): List<Entry> = withContext(Dispatchers.IO) {
        directory.listFiles().orEmpty()
            .filter { it.isFile && it.extension in setOf("pending", "done") && it.nameWithoutExtension.toLongOrNull() != null }
            .map(::Entry)
            .sortedByDescending { it.time }
    }

    suspend fun delete(entry: Entry): Boolean = withContext(Dispatchers.IO) {
        lock.withLock { entry in list() && entry.file.delete() }
    }

    // Only the app owns this gate. One approved prompt, including all its edits, is one undo point.
    suspend fun run(
        prompt: String,
        changes: String,
        before: AiSnapshot,
        current: suspend () -> AiSnapshot,
        publish: suspend () -> Unit,
    ) = withContext(Dispatchers.IO) {
        lock.withLock {
            check(current() == before) { "Stale plan" }
            check(directory.isDirectory || directory.mkdirs())
            val previous = list()
            val time = maxOf(System.currentTimeMillis(), (previous.firstOrNull()?.time ?: 0) + 1)
            val record = AiRecord(time, prompt, changes, before)
            val text = before.json(time).put("prompt", prompt).put("changes", changes).toString()
            val staging = File(directory, "writing")
            val pending = File(directory, "$time.pending")
            try {
                val bytes = text.toByteArray()
                require(bytes.size.toLong() <= BackupZip.MAX_JSON_SIZE)
                staging.outputStream().use {
                    it.write(bytes)
                    it.fd.sync()
                }
                check(staging.renameTo(pending))
                check(Entry(pending).read() == record)
                check(current() == before) { "Stale plan" }
            } catch (error: Exception) {
                staging.delete()
                pending.delete()
                throw error
            }
            previous.drop(KEEP - 1).forEach { old ->
                if (!old.file.delete()) {
                    pending.delete()
                    error("Could not rotate AI backups")
                }
            }
            publish()
            check(pending.renameTo(File(directory, "$time.done")))
        }
    }

    companion object {
        private const val KEEP = 10
        private val lock = Mutex()
    }
}
