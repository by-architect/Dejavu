/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import android.content.SharedPreferences
import org.mozilla.fenix.utils.Settings

/**
 * A preferences file whose settings a backup holds whole, as typed values by key, see [PrefsSnapshot]. A key added to
 * the file later is in the next backup by itself; only keys that belong to this install rather than to the user are
 * left out, see [isDeviceKey].
 *
 * @property id The name the backup gives the file, the same on every phone and in every build of Dejavu.
 * @property fileName The name of the preferences file on this phone.
 * @property isDeviceKey Whether a key belongs to this install: counters, dates, ids, migrations, prompts already
 *   shown and the like. A backup leaves those out, and restoring keeps the ones of this phone.
 */
internal class PrefsStore(
    val id: String,
    val fileName: (Context) -> String,
    val isDeviceKey: (String) -> Boolean,
) {
    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(fileName(context), Context.MODE_PRIVATE)
}

/**
 * What a backup holds and what it leaves out. Every setting of Dejavu has to be in a backup, see README.md next to this
 * file: a new preferences file is either one of [PREFS], or named in [OWN_SECTIONS] or [LEFT_OUT] with the reason.
 * BackupStoresTest fails for a preferences file of Dejavu that is in none of them.
 */
internal object BackupStores {
    /** Dejavu's own settings, see [org.mozilla.fenix.dejavu.settings.DejavuSettings]. */
    val DEJAVU = PrefsStore(
        id = "dejavu",
        fileName = { "kaizen_settings" },
        isDeviceKey = { it in DEJAVU_DEVICE_KEYS },
    )

    /** Firefox's settings, see [Settings]. */
    val FENIX = PrefsStore(
        id = "fenix",
        fileName = { Settings.FENIX_PREFERENCES },
        isDeviceKey = ::isFenixDeviceKey,
    )

    /**
     * The settings screens keep the switches they have no setting of their own for in the app's default preferences,
     * named after the app, which differ between builds of Dejavu.
     */
    val APP = PrefsStore(
        id = "app",
        fileName = { context -> "${context.packageName}_preferences" },
        isDeviceKey = ::isFenixDeviceKey,
    )

    /** The search engines picked, hidden, turned off and added, by their ids. */
    val SEARCH = PrefsStore(
        id = "search",
        fileName = { "mozac_feature_search_metadata" },
        isDeviceKey = { false },
    )

    val PREFS: List<PrefsStore> = listOf(DEJAVU, FENIX, APP, SEARCH)

    /** Preferences files of Dejavu a backup holds in sections of their own, see [DejavuBackup]. */
    val OWN_SECTIONS: Map<String, String> = mapOf(
        "kaizen_workspaces" to "workspaces, pinned tabs, folders and essentials",
        "kaizen_containers" to "containers",
        "dejavu_wallpapers" to "wallpapers, with their pictures",
        "kaizen_sync" to "how workspaces sync, without the account",
        "dejavu_secrets" to "custom actions, with their tokens",
    )

    /** Preferences files of Dejavu a backup leaves out, as they belong to this phone. */
    val LEFT_OUT: Map<String, String> = mapOf(
        AutoBackup.PREFS_NAME to "where and how often this phone backs up",
        "dejavu_ai" to "AI connections and credentials protected by this device",
        "dejavu_data_start" to "when this install started, for the tour of new features",
        "dejavu_share_offers" to "which apps this phone already offered as share actions",
    )

    /**
     * Firefox keeps some settings in DataStore files instead of preferences, like the desktop site of new tabs, whether
     * pages can be translated and the voice that reads pages aloud. A backup holds every DataStore file whole, see
     * [isDataStoreBackedUp], but these, which hold the state of this install.
     */
    val DATA_STORES_LEFT_OUT: Map<String, String> = mapOf(
        "debug_settings.preferences_pb" to "Firefox's debug settings",
        "tab_manager_ui_state.preferences_pb" to "how the tabs tray was left",
        "pocket_recommendations_selected_categories.pb" to "Pocket stories, which Dejavu does not show",
    )

    /** The folder Android's DataStore keeps its files in. */
    const val DATA_STORE_FOLDER = "datastore"

    /** A DataStore file larger than this holds no settings. */
    const val MAX_DATA_STORE_SIZE = 1024L * 1024

    /** Whether the DataStore file [name] is in backups. */
    fun isDataStoreBackedUp(name: String): Boolean =
        BackupZip.isPlainName(name) && name !in DATA_STORES_LEFT_OUT &&
            (name.endsWith(".preferences_pb") || name.endsWith(".pb"))

    fun isSearchEngine(name: String): Boolean = BackupZip.isPlainName(name) && name.endsWith(".xml")

    // Kept by DejavuDefaults, uBlock Origin, the welcome pages and Clear data for this install; custom actions are in
    // the encrypted preferences, which a backup holds on its own.
    private val DEJAVU_DEVICE_KEYS = setOf(
        "defaults_version",
        "dns_off_notice",
        "search_defaults_version",
        "ublock_origin",
        "welcome_seen",
        "whats_new_seen",
        "cleared_data_at",
        "custom_actions",
        "tips_enabled",
    )

    /**
     * Firefox keeps settings and the state of this install in the same files: counters, dates, migrations, prompts
     * shown, attribution and ids. Their keys follow these patterns; settings' keys do not.
     */
    private val FENIX_DEVICE_PATTERNS = listOf(
        "(^|_)counts?($|_)", "(^|_)times($|_)", "timestamp", "_time($|_)", "(^|_)last_", "(^|_)first_", "migrat",
        "^deleted_", "nimbus", "distribution", "widget_(ids|installed|previews)", "context_id", "cutoff",
        "deferred_until", "^growth_", "^terms_", "onboarding", "font_list", "_shown($|_)", "_sent($|_)", "_submitted",
        "^is_user_", "^(adjust|utm|referral|rtamo)_", "^has_", "_dismissed", "^should_show", "_cfr($|_)",
        "hidden_engines_restored", "encryption_key_generated", "fxa_signed_in", "(installed|enabled)_addons",
        "bookmarks_size", "^default_browser$", "^glean_", "^setup_(checklist|step)", "exit_info", "_opened$",
        "sync_device_name", "crash_pull", "camera_permissions_needed", "^is_first", "lens_camera_last_mode",
        "^experiments?_fetched", "_index$", "_version$",
    ).map(::Regex)

    /** Whether [key], a key of Firefox's settings, belongs to this install rather than to the user. */
    fun isFenixDeviceKey(key: String): Boolean {
        val name = key.removePrefix("pref_key_")
        if (name == "should_show_custom_tab_extensions") return false
        return FENIX_DEVICE_PATTERNS.any { it.containsMatchIn(name) }
    }
}

/**
 * The settings of one preferences file as a backup holds them: booleans, numbers, texts and sets of texts by key,
 * without the keys of this install, see [PrefsStore.isDeviceKey].
 */
internal object PrefsSnapshot {
    fun take(store: PrefsStore, preferences: SharedPreferences): Map<String, Any> =
        preferences.all
            .filterKeys { !store.isDeviceKey(it) }
            .mapNotNull { (key, value) -> value?.takeIf(::isBackedUp)?.let { key to it } }
            .toMap()

    /**
     * Puts [values] in place of the settings of [preferences], keeping the keys of this install, and writes them at
     * once rather than later, as Dejavu restarts right after a restore. Values of other types are left out.
     */
    fun restore(store: PrefsStore, preferences: SharedPreferences, values: Map<String, Any>) {
        val editor = preferences.edit()
        preferences.all.keys.filterNot(store.isDeviceKey).forEach { editor.remove(it) }
        values.filterKeys { !store.isDeviceKey(it) }.forEach { (key, value) -> editor.putValue(key, value) }
        check(editor.commit()) { "Could not restore ${store.id} preferences" }
    }

    private fun isBackedUp(value: Any): Boolean =
        value is Boolean || value is Int || value is Long || value is Float || value is String || value is Set<*>

    private fun SharedPreferences.Editor.putValue(key: String, value: Any) {
        when (value) {
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
            is Float -> putFloat(key, value)
            is String -> putString(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }
}
