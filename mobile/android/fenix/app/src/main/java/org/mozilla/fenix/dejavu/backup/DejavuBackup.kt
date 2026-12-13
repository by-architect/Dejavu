/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.util.Base64
import java.security.MessageDigest
import mozilla.components.browser.state.state.ContainerState
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.fenix.dejavu.actions.CustomAction
import org.mozilla.fenix.dejavu.containers.ContainerColor
import org.mozilla.fenix.dejavu.sync.DejavuSyncSource
import org.mozilla.fenix.dejavu.sync.string
import org.mozilla.fenix.dejavu.workspaces.WorkspaceSerializer
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState
import org.mozilla.fenix.dejavu.workspaces.WorkspaceWallpaper
import org.mozilla.fenix.dejavu.workspaces.readWallpapers
import org.mozilla.fenix.dejavu.workspaces.writeWallpapers

/** An open tab of a backup, opened again without loading it when the backup is restored. */
internal data class BackupTab(
    val id: String,
    val url: String,
    val title: String,
    val contextId: String?,
    val workspaceId: String,
)

/** A container of a backup. Temporary containers are left out. */
internal data class BackupContainer(
    val contextId: String,
    val name: String,
    val color: ContainerColor,
    val icon: ContainerState.Icon,
)

/**
 * What a backup keeps of syncing workspaces: whether this device syncs with Zen and its unpinned tabs too, and which
 * browser workspaces follow. Never the account, its keys or anything else secret.
 */
internal data class BackupSync(val enabled: Boolean, val normalTabs: Boolean, val source: DejavuSyncSource?)

/** Why a backup was made, which its file name tells too. */
internal enum class BackupKind(val key: String) {
    /** Saved by the user to a file of their choice. */
    MANUAL("manual"),

    /** Made by itself after settings changed, see [AutoBackup]. */
    AUTO("auto"),

    /** Made by itself just before a restore, so the restore can be taken back. */
    BEFORE_RESTORE("before-restore"),
    ;

    companion object {
        fun fromKey(key: String?): BackupKind = entries.firstOrNull { it.key == key } ?: MANUAL
    }
}

/**
 * A backup of Dejavu, which backup.json holds in the backup file, see [BackupJson]. The pictures of the [wallpapers]
 * and the [searchEngines] go next to it in the file, see [BackupZip].
 *
 * @property appVersion The version of Dejavu that made it.
 * @property createdAt When it was made, in milliseconds.
 * @property kind Why it was made.
 * @property state The workspaces, pinned tabs, folders, essentials and split views, as they are saved on the phone.
 * @property tabs The open tabs that are not private.
 * @property wallpapers The wallpapers of the workspaces that have one, by workspace id.
 * @property settings The settings of every [PrefsStore], by [PrefsStore.id], as typed values by key.
 * @property customActions The custom actions, with any tokens they hold, or `null` when the file has none at all.
 * @property sync What the backup keeps of syncing workspaces, or `null` when the file has nothing of it.
 * @property geckoPrefs The prefs of about:config the user changed, see [GeckoPrefs], or `null` for none.
 * @property siteSettings What sites were allowed or denied, see [SiteSettings], or `null` for none.
 * @property searchEngines The search engines the user added, as the files Firefox keeps them in, by file name.
 * @property dataStores The settings Firefox keeps in DataStore files, as those files, by file name, see
 *   [BackupStores.isDataStoreBackedUp].
 */
internal class DejavuBackup(
    val appVersion: String,
    val createdAt: Long,
    val state: WorkspaceState,
    val tabs: List<BackupTab>,
    val containers: List<BackupContainer>,
    val wallpapers: Map<String, WorkspaceWallpaper>,
    val settings: Map<String, Map<String, Any>>,
    val customActions: List<CustomAction>?,
    val sync: BackupSync?,
    val kind: BackupKind = BackupKind.MANUAL,
    val geckoPrefs: Map<String, Any>? = null,
    val siteSettings: SiteSettings? = null,
    val searchEngines: Map<String, String> = emptyMap(),
    val dataStores: Map<String, ByteArray> = emptyMap(),
) {
    /** The user's own workspaces, without those showing the tabs of a device on the account, which sync brings. */
    val ownWorkspaceIds: Set<String>
        get() = state.workspaces.filter { it.device == null }.map { it.id }.toSet()

    /** What the backup holds, for the user to confirm restoring it. */
    val summary: BackupSummary
        get() {
            val own = ownWorkspaceIds
            val pinnedTabIds = state.pins.mapNotNull { it.tabId }.toSet()
            return BackupSummary(
                workspaces = own.size,
                pinnedTabs = state.pins.count { !it.isFolder && !it.essential && it.workspaceId in own },
                essentials = state.pins.count { it.essential },
                folders = state.pins.count { it.isFolder && it.workspaceId in own },
                containers = containers.size,
                tabs = tabs.count { it.id !in pinnedTabIds && it.workspaceId in own },
                settings = settings.values.sumOf { it.size } + dataStores.size,
                customActions = customActions?.size ?: 0,
                geckoPrefs = geckoPrefs?.size ?: 0,
                sitePermissions = (siteSettings?.sites?.size ?: 0) + (siteSettings?.gecko?.size ?: 0),
                searchEngines = searchEngines.size,
            )
        }
}

/** How much of each kind a backup holds; [tabs] counts the open tabs that are not pinned. */
internal data class BackupSummary(
    val workspaces: Int,
    val pinnedTabs: Int,
    val essentials: Int,
    val folders: Int,
    val containers: Int,
    val tabs: Int,
    val settings: Int = 0,
    val customActions: Int = 0,
    val geckoPrefs: Int = 0,
    val sitePermissions: Int = 0,
    val searchEngines: Int = 0,
)

/** What reading a backup file found. */
internal sealed interface BackupRead {
    /** A backup this version of Dejavu restores. */
    class Found(val backup: DejavuBackup) : BackupRead

    /** No backup of Dejavu, or a damaged one. */
    data object NotBackup : BackupRead

    /** A backup of a newer version of Dejavu, which this one cannot be sure to read right. */
    data object TooNew : BackupRead
}

/**
 * Reads and writes backup.json, the heart of a backup file:
 *
 * ```
 * {
 *   "format": "dejavu-backup", "formatVersion": 1, "appVersion": "5.0.0", "createdAt": 1763078400000, "kind": "auto",
 *   "workspaces": { the workspaces as the phone saves them, see WorkspaceSerializer },
 *   "tabs": [{ "id", "url", "title", "contextId", "workspaceId" }],
 *   "containers": [{ "contextId", "name", "color", "icon" }],
 *   "wallpapers": { by workspace id: { "file", "intensity", "colors", "light", "dark", "lightLook" } },
 *   "settings": { by store: { by key: { "type", "value" } } }, the type "boolean", "int", "long", "float", "string"
 *     or "strings",
 *   "customActions": [ custom actions as CustomAction.toJson writes them ],
 *   "sync": { "enabled", "normalTabs", "source": "zen" | "firefox" },
 *   "geckoPrefs": { by name: { "type": "boolean" | "int" | "string", "value" } },
 *   "siteSettings": { "sites": [{ "origin", "camera", ... }], "gecko": [ permissions as GeckoView writes them ] },
 *   "searchEngines": [ the names of the files in the folder search-engines of the backup ],
 *   "dataStores": { by file name: the file, in base64 }
 * }
 * ```
 *
 * A newer Dejavu may add to it; [VERSION] only goes up when an older Dejavu could no longer read it right.
 */
internal object BackupJson {
    const val FORMAT = "dejavu-backup"
    const val VERSION = 1

    private const val TYPE = "type"
    private const val VALUE = "value"
    private const val BOOLEAN = "boolean"
    private const val INT = "int"
    private const val LONG = "long"
    private const val FLOAT = "float"
    private const val STRING = "string"
    private const val STRINGS = "strings"

    /**
     * The keys of backup.json that change without the user changing anything: when and why it was made, and the tabs,
     * as pages load and tabs open and close. See [fingerprint].
     */
    private val VOLATILE_KEYS = setOf("createdAt", "kind", "appVersion", "tabs")

    /** The keys of the workspaces that follow the open tabs rather than the user's choices. */
    private val VOLATILE_WORKSPACE_KEYS =
        setOf("active", "assignments", "tabTitles", "tabSyncIds", "openedByPages", "splits")

    /**
     * The keys of a workspace or a pinned tab that follow whether its tab is open and what it shows: a pinned tab takes
     * the title of its page until the user names it, see `staticLabel`.
     */
    private val VOLATILE_ITEM_KEYS = setOf("tabId", "openUrl", "openTitle", "updatedAt")

    fun write(backup: DejavuBackup): String = toJson(backup).toString()

    fun toJson(backup: DejavuBackup): JSONObject = JSONObject()
        .put("format", FORMAT)
        .put("formatVersion", VERSION)
        .put("appVersion", backup.appVersion)
        .put("createdAt", backup.createdAt)
        .put("kind", backup.kind.key)
        .put("workspaces", JSONObject(WorkspaceSerializer.write(backup.state)))
        .put("tabs", JSONArray().apply { backup.tabs.forEach { put(tabJson(it)) } })
        .put("containers", JSONArray().apply { backup.containers.forEach { put(containerJson(it)) } })
        .put("wallpapers", JSONObject(writeWallpapers(backup.wallpapers)))
        .put(
            "settings",
            JSONObject().apply {
                backup.settings.toSortedMap().forEach { (store, values) -> put(store, typedMap(values)) }
            },
        )
        .putOpt("customActions", backup.customActions?.let { actions -> JSONArray(actions.map { it.toJson() }) })
        .putOpt("sync", backup.sync?.let(::syncJson))
        .putOpt("geckoPrefs", backup.geckoPrefs?.let(::typedMap))
        .putOpt("siteSettings", backup.siteSettings?.let(SiteSettingsJson::write))
        .put("searchEngines", JSONArray(backup.searchEngines.keys.sorted()))
        .put(
            "dataStores",
            JSONObject().apply {
                backup.dataStores.toSortedMap().forEach { (name, bytes) ->
                    put(name, Base64.encodeToString(bytes, Base64.NO_WRAP))
                }
            },
        )

    /**
     * Reads backup.json from [text]. Workspaces that cannot be read make it no backup, as do their absence; anything
     * else that cannot be read is left out. The search engines' files are not in backup.json, see [BackupZip].
     *
     * @param defaultName The name of a workspace that has none.
     */
    @Suppress("ReturnCount")
    fun read(
        text: String,
        defaultName: String,
        now: Long,
        searchEngines: Map<String, String> = emptyMap(),
    ): BackupRead {
        val root = runCatching { JSONObject(text.removePrefix(BYTE_ORDER_MARK)) }.getOrNull()
        if (root == null || root.optString("format") != FORMAT) return BackupRead.NotBackup
        val version = root.optInt("formatVersion")
        if (version > VERSION) return BackupRead.TooNew
        if (version < 1) return BackupRead.NotBackup
        val workspaces = root.optJSONObject("workspaces")
        val workspaceCount = workspaces?.optJSONArray("workspaces")?.length() ?: 0
        if (workspaces == null || workspaceCount == 0) return BackupRead.NotBackup
        val state = runCatching { WorkspaceSerializer.read(workspaces.toString(), defaultName, now) }.getOrNull()
        if (state == null || state.workspaces.none { it.device == null }) return BackupRead.NotBackup
        val engineNames = root.optJSONArray("searchEngines").stringList().toSet()
        return BackupRead.Found(
            DejavuBackup(
                appVersion = root.optString("appVersion"),
                createdAt = root.optLong("createdAt"),
                kind = BackupKind.fromKey(root.optString("kind")),
                state = state,
                tabs = root.optJSONArray("tabs").objectList().mapNotNull(::tabOf),
                containers = root.optJSONArray("containers").objectList().mapNotNull(::containerOf),
                wallpapers = readWallpapers(root.optJSONObject("wallpapers")?.toString()),
                settings = root.optJSONObject("settings")?.let { stores ->
                    stores.keys().asSequence().mapNotNull { store ->
                        stores.optJSONObject(store)?.let { store to untypedMap(it) }
                    }.toMap()
                }.orEmpty(),
                customActions = root.optJSONArray("customActions")?.let { actions ->
                    actions.objectList().mapNotNull { CustomAction.fromJson(it) }
                },
                sync = root.optJSONObject("sync")?.let(::syncOf),
                geckoPrefs = root.optJSONObject("geckoPrefs")?.let(::untypedMap)
                    ?.filterValues { it is Boolean || it is Int || it is String },
                siteSettings = root.optJSONObject("siteSettings")?.let(SiteSettingsJson::read),
                searchEngines = searchEngines.filterKeys(engineNames::contains),
                dataStores = root.optJSONObject("dataStores")?.let(::dataStoresOf).orEmpty(),
            ),
        )
    }

    /**
     * A digest of the settings [json], a backup.json, holds: the same for two backups whose settings, workspaces,
     * containers and the like are the same, whatever their tabs and when they were made.
     */
    fun fingerprint(json: JSONObject): String {
        val copy = JSONObject(json.toString())
        VOLATILE_KEYS.forEach { copy.remove(it) }
        copy.optJSONObject("workspaces")?.let { workspaces ->
            VOLATILE_WORKSPACE_KEYS.forEach { workspaces.remove(it) }
            workspaces.optJSONArray("workspaces").objectList().forEach { item ->
                VOLATILE_ITEM_KEYS.forEach(item::remove)
            }
            workspaces.optJSONArray("pins").objectList().forEach { pin ->
                VOLATILE_ITEM_KEYS.forEach(pin::remove)
                if (!pin.optBoolean("staticLabel")) pin.remove("title")
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical(copy).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** [value] written with the keys of every object in order, so equal contents give equal texts. */
    private fun canonical(value: Any?): String = when (value) {
        is JSONObject -> value.keys().asSequence().sorted().joinToString(",", "{", "}") { key ->
            JSONObject.quote(key) + ":" + canonical(value.opt(key))
        }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonical(value.opt(it)) }
        is String -> JSONObject.quote(value)
        null, JSONObject.NULL -> "null"
        else -> value.toString()
    }

    private fun dataStoresOf(json: JSONObject): Map<String, ByteArray> =
        json.keys().asSequence()
            .filter { BackupZip.isPlainName(it) && BackupStores.isDataStoreBackedUp(it) }
            .mapNotNull { name ->
                runCatching { Base64.decode(json.getString(name), Base64.NO_WRAP) }.getOrNull()
                    ?.takeIf { it.size <= BackupStores.MAX_DATA_STORE_SIZE }
                    ?.let { name to it }
            }
            .toMap()

    private fun tabJson(tab: BackupTab) = JSONObject()
        .put("id", tab.id)
        .put("url", tab.url)
        .put("title", tab.title)
        .putOpt("contextId", tab.contextId)
        .put("workspaceId", tab.workspaceId)

    private fun tabOf(item: JSONObject): BackupTab? {
        val id = item.text("id") ?: return null
        val url = item.text("url") ?: return null
        val workspaceId = item.text("workspaceId") ?: return null
        return BackupTab(id, url, item.string("title").orEmpty(), item.text("contextId"), workspaceId)
    }

    private fun containerJson(container: BackupContainer) = JSONObject()
        .put("contextId", container.contextId)
        .put("name", container.name)
        .put("color", container.color.key)
        .put("icon", container.icon.icon)

    private fun containerOf(item: JSONObject): BackupContainer? {
        val contextId = item.text("contextId") ?: return null
        val name = item.text("name") ?: return null
        val color = ContainerColor.fromKey(item.string("color"))?.takeIf { it != ContainerColor.WHITE }
            ?: ContainerColor.GRAY
        val icon = ContainerState.Icon.entries.firstOrNull { it.icon == item.string("icon") }
            ?: ContainerState.Icon.CIRCLE
        return BackupContainer(contextId, name, color, icon)
    }

    private fun syncJson(sync: BackupSync) = JSONObject()
        .put("enabled", sync.enabled)
        .put("normalTabs", sync.normalTabs)
        .putOpt("source", sync.source?.key)

    private fun syncOf(item: JSONObject) = BackupSync(
        enabled = item.optBoolean("enabled", true),
        normalTabs = item.optBoolean("normalTabs"),
        source = DejavuSyncSource.fromKey(item.string("source")),
    )

    private fun typedMap(values: Map<String, Any>): JSONObject =
        JSONObject().apply { values.toSortedMap().forEach { (key, value) -> putOpt(key, typed(value)) } }

    private fun untypedMap(values: JSONObject): Map<String, Any> =
        values.keys().asSequence().mapNotNull { key -> values.optJSONObject(key)?.let(::untyped)?.let { key to it } }
            .toMap()

    /** [value], a value of the preferences, with its type, so it is read back as the same type; `null` for others. */
    private fun typed(value: Any): JSONObject? = when (value) {
        is Boolean -> JSONObject().put(TYPE, BOOLEAN).put(VALUE, value)
        is Int -> JSONObject().put(TYPE, INT).put(VALUE, value)
        is Long -> JSONObject().put(TYPE, LONG).put(VALUE, value)
        // Written the way it reads, 0.6 rather than 0.6000000238418579.
        is Float -> JSONObject().put(TYPE, FLOAT).put(VALUE, value.toString().toDouble())
        is String -> JSONObject().put(TYPE, STRING).put(VALUE, value)
        is Set<*> -> JSONObject().put(TYPE, STRINGS).put(VALUE, JSONArray(value.filterIsInstance<String>().sorted()))
        else -> null
    }

    private fun untyped(item: JSONObject): Any? {
        val value = item.opt(VALUE)
        return when (item.optString(TYPE)) {
            BOOLEAN -> value as? Boolean
            INT -> (value as? Number)?.toInt()
            LONG -> (value as? Number)?.toLong()
            FLOAT -> (value as? Number)?.toFloat()
            STRING -> value as? String
            STRINGS -> (value as? JSONArray)?.stringList()?.toSet()
            else -> null
        }
    }

    private fun JSONArray?.stringList(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { opt(it) as? String }

    private const val BYTE_ORDER_MARK = "﻿"
}
