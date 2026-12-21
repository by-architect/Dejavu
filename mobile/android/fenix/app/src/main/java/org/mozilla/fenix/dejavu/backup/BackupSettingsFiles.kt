/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.util.Xml
import androidx.datastore.preferences.core.PreferencesFileSerializer
import java.io.File
import org.mozilla.fenix.settings.settingssearch.RecentSettingsSearchesSerializer
import org.xmlpull.v1.XmlPullParser

internal object BackupSettingsFiles {
    const val SEARCH_ENGINES_FOLDER = "search-engines"

    private val recentSearches = setOf("recent_searches.pb", "secret_settings_recent_searches.pb")
    private val resettable = recentSearches + setOf(
        "fenix_preferences.preferences_pb",
        "translations_enabled_settings.preferences_pb",
        "listen_to_page_settings.preferences_pb",
        "summarization_feature_settings.preferences_pb",
        "ai_feature_block_storage.preferences_pb",
    )

    suspend fun valid(backup: DejavuBackup): Boolean = runCatching {
        backup.dataStores.orEmpty().forEach { (name, bytes) ->
            when {
                name.endsWith(".preferences_pb") -> PreferencesFileSerializer.readFrom(bytes.inputStream())
                name in recentSearches -> RecentSettingsSearchesSerializer.readFrom(bytes.inputStream())
            }
        }
        backup.searchEngines.orEmpty().values.forEach { text ->
            val parser = Xml.newPullParser()
            parser.setInput(text.reader())
            check(parser.nextTag() == XmlPullParser.START_TAG)
            check(parser.name == "OpenSearchDescription" || parser.name == "SearchPlugin")
            var closed = false
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                check(!closed || parser.eventType != XmlPullParser.START_TAG)
                if (parser.eventType == XmlPullParser.END_TAG && parser.depth == 1) closed = true
            }
            check(closed)
        }
    }.isSuccess

    fun restore(root: File, backup: DejavuBackup): Boolean {
        val engines = backup.searchEngines?.let { files ->
            val folder = File(root, SEARCH_ENGINES_FOLDER)
            replace(folder, files, BackupZip.MAX_SEARCH_ENGINE_SIZE, BackupStores::isSearchEngine) { it.toByteArray() }
        } ?: true
        val stores = backup.dataStores?.let { files ->
            val folder = File(root, BackupStores.DATA_STORE_FOLDER)
            replace(folder, files, BackupStores.MAX_DATA_STORE_SIZE, resettable::contains) { it }
        } ?: true
        return engines && stores
    }

    private fun <T> replace(
        folder: File,
        files: Map<String, T>,
        limit: Long,
        mayRemove: (String) -> Boolean,
        bytes: (T) -> ByteArray,
    ): Boolean {
        val copied = files.all { (name, value) ->
            val file = File(folder, name)
            BackupZip.isPlainName(name) && file.length() <= limit && BackupZip.copyTo(bytes(value).inputStream(), file)
        }
        if (!copied || !folder.exists()) return copied
        val existing = folder.listFiles() ?: return false
        return existing.filter { it.isFile && it.length() <= limit && it.name !in files && mayRemove(it.name) }
            .all { it.delete() }
    }
}
