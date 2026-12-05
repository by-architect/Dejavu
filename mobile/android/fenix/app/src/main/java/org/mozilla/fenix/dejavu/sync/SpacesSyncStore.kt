/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.sync

import android.util.AtomicFile
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Dejavu remembers about the spaces collection between syncs.
 *
 * @property syncId The collection's sync id in meta/global. When another device resets the collection it changes, and
 *   Dejavu then syncs everything again.
 * @property lastModified Server time of the collection when it was last synced, in decimal seconds.
 * @property keysModified Server time of crypto/keys when it was last read.
 * @property account Storage user the data belongs to.
 * @property lastSynced Local time of the last complete sync, in milliseconds.
 * @property server The server's copy of every record Dejavu applied or uploaded, tombstones included. Local data is
 *   compared with it to find what to upload, and records start from it so fields Dejavu does not show are kept.
 * @property failed Incoming records that could not be applied yet; they are applied again on every sync.
 * @property seen Tabs that are not pinned, by sync id, as they were here at the end of the last sync. A tab that
 *   changed since then is uploaded, and one that is gone was closed here, so it is deleted on the server.
 * @property opened Tabs the current sync opened, which may not show in the browser before it ends.
 * @property closedElsewhere Tabs, by sync id, that another device deleted, newest last. Tabs closed by sync cannot be
 *   reopened here, so one of them open here again is one the browser brought back, like from before the sync closed
 *   it, and it closes again rather than going back to the other devices.
 * @property essentialsChecked Whether synced essentials already showed if Zen keeps them per container, see
 *   [separatesEssentials]. They are only looked at until they do, once per account.
 */
internal class SpacesSyncData(
    var syncId: String? = null,
    var lastModified: String? = null,
    var keysModified: String? = null,
    var account: String? = null,
    var lastSynced: Long = 0L,
    val server: MutableMap<String, SpacesRecord> = LinkedHashMap(),
    val failed: MutableMap<String, SpacesRecord> = LinkedHashMap(),
    val seen: MutableMap<String, String> = LinkedHashMap(),
    val opened: MutableSet<String> = LinkedHashSet(),
    val closedElsewhere: MutableSet<String> = LinkedHashSet(),
    var essentialsChecked: Boolean = false,
) {
    /** Forgets the collection, so the next sync downloads everything and uploads whatever differs locally. */
    fun resetCollection() {
        lastModified = null
        server.clear()
        failed.clear()
        seen.clear()
        opened.clear()
        closedElsewhere.clear()
    }

    /** Remembers that another device deleted tab [syncId], see [closedElsewhere], keeping the newest ones only. */
    fun rememberClosedElsewhere(syncId: String) {
        closedElsewhere.remove(syncId)
        closedElsewhere.add(syncId)
        while (closedElsewhere.size > CLOSED_ELSEWHERE_LIMIT) closedElsewhere.remove(closedElsewhere.first())
    }

    private companion object {
        const val CLOSED_ELSEWHERE_LIMIT = 500
    }

    /** Forgets everything about the server, like after signing out. */
    fun resetAll() {
        syncId = null
        keysModified = null
        account = null
        lastSynced = 0L
        essentialsChecked = false
        resetCollection()
    }
}

/** Keeps [SpacesSyncData] in a JSON file. Not thread safe; the sync engine uses it from one sync at a time. */
internal class SpacesSyncStore(file: File) {
    private val file = AtomicFile(file)
    private var cached: SpacesSyncData? = null

    fun load(): SpacesSyncData = cached ?: read().also { cached = it }

    fun save(data: SpacesSyncData) {
        cached = data
        val json = JSONObject()
            .put("version", VERSION)
            .putNullable("syncId", data.syncId)
            .putNullable("lastModified", data.lastModified)
            .putNullable("keysModified", data.keysModified)
            .putNullable("account", data.account)
            .put("lastSynced", data.lastSynced)
            .put("server", JSONArray().apply { data.server.values.forEach { put(it.toCleartext()) } })
            .put("failed", JSONArray().apply { data.failed.values.forEach { put(it.toCleartext()) } })
            .put("seen", JSONObject(data.seen.toMap()))
            .put("closedElsewhere", JSONArray(data.closedElsewhere.toList()))
            .put("essentialsChecked", data.essentialsChecked)
        val stream = file.startWrite()
        try {
            stream.write(SyncJson.stringify(json).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (e: IOException) {
            file.failWrite(stream)
            throw e
        }
    }

    fun clear() {
        cached = SpacesSyncData()
        file.delete()
    }

    private fun read(): SpacesSyncData {
        val json = runCatching { JSONObject(String(file.readFully(), Charsets.UTF_8)) }.getOrNull()
        if (json == null || json.optInt("version") != VERSION) return SpacesSyncData()
        fun records(key: String) = LinkedHashMap<String, SpacesRecord>().apply {
            val array = json.optJSONArray(key) ?: return@apply
            for (index in 0 until array.length()) {
                array.optJSONObject(index)?.let { SpacesRecord.fromCleartext(it) }?.let { put(it.id, it) }
            }
        }
        return SpacesSyncData(
            syncId = json.string("syncId"),
            lastModified = json.string("lastModified"),
            keysModified = json.string("keysModified"),
            account = json.string("account"),
            lastSynced = json.optLong("lastSynced"),
            server = records("server"),
            failed = records("failed"),
            seen = LinkedHashMap<String, String>().apply {
                val seen = json.optJSONObject("seen") ?: return@apply
                seen.keys().forEach { key -> seen.string(key)?.let { put(key, it) } }
            },
            closedElsewhere = json.strings("closedElsewhere").orEmpty().toCollection(LinkedHashSet()),
            essentialsChecked = json.optBoolean("essentialsChecked"),
        )
    }

    private companion object {
        const val VERSION = 1
    }
}
