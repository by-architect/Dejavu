/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.util.JsonReader
import android.util.JsonToken
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the JSON files of a Zen profile into org.json objects, leaving out what bringing workspaces in never reads.
 * Firefox's session file holds the history, closed tabs, form data and cookies of every tab, tens of megabytes in a
 * profile with many tabs, so of a window only its tabs, spaces, folders and split views are read, and of a tab only its
 * flags with the addresses and titles of its pages.
 */
internal object ZenJson {
    /** The JSON object [bytes] hold, trimmed, or `null` when they hold none. */
    fun readRoot(bytes: ByteArray): JSONObject? {
        val start = if (hasByteOrderMark(bytes)) BYTE_ORDER_MARK.size else 0
        val input = InputStreamReader(ByteArrayInputStream(bytes, start, bytes.size - start), Charsets.UTF_8)
        return runCatching {
            JsonReader(input).use { reader ->
                if (reader.peek() != JsonToken.BEGIN_OBJECT) return null
                reader.readObject { key ->
                    when (key) {
                        "windows" -> readArray { readObject(JsonReader::windowValue) }
                        "tabs" -> readArray { readObject(JsonReader::tabValue) }
                        in ROOT_KEYS -> readValue()
                        else -> skip()
                    }
                }
            }
        }.getOrNull()
    }

    private fun hasByteOrderMark(bytes: ByteArray): Boolean =
        bytes.size >= BYTE_ORDER_MARK.size && BYTE_ORDER_MARK.indices.all { bytes[it] == BYTE_ORDER_MARK[it] }

    // What the sidebar of zen-sessions.jsonlz4 keeps next to its tabs, and what containers.json and
    // zen-spaces-sync.json hold.
    private val ROOT_KEYS = setOf("spaces", "folders", "splitViewData", "identities", "containers", "uploaded")

    private val BYTE_ORDER_MARK = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
}

private fun JsonReader.windowValue(key: String): Any? = when (key) {
    "tabs" -> readArray { readObject(JsonReader::tabValue) }
    "spaces", "folders", "splitViewData" -> readValue()
    else -> skip()
}

/** The flags of a tab, its pages with only their addresses and titles, and the page Zen pinned it with. */
private fun JsonReader.tabValue(key: String): Any? = when {
    key == "entries" -> readArray { readObject(JsonReader::pageValue) }
    key == "_zenPinnedInitialState" -> readObject { name ->
        if (name == "entry") readObject(JsonReader::pageValue) else skip()
    }
    key == "image" -> skip()
    peek() == JsonToken.BEGIN_OBJECT || peek() == JsonToken.BEGIN_ARRAY -> skip()
    else -> readValue()
}

private fun JsonReader.pageValue(key: String): Any? = if (key == "url" || key == "title") readValue() else skip()

/** The object here, with the values [value] reads for its keys, leaving out the ones it skips; none for no object. */
private fun JsonReader.readObject(value: JsonReader.(String) -> Any?): JSONObject? {
    if (peek() != JsonToken.BEGIN_OBJECT) return skip()
    val result = JSONObject()
    beginObject()
    while (hasNext()) {
        val name = nextName()
        value(name)?.let { result.put(name, it) }
    }
    endObject()
    return result
}

/** The array here, with the items [item] reads, in their places; none for no array. */
private fun JsonReader.readArray(item: JsonReader.() -> Any?): JSONArray? {
    if (peek() != JsonToken.BEGIN_ARRAY) return skip()
    val result = JSONArray()
    beginArray()
    while (hasNext()) result.put(item() ?: JSONObject.NULL)
    endArray()
    return result
}

/** The value here, whole, as org.json would read it. */
private fun JsonReader.readValue(): Any? = when (peek()) {
    JsonToken.BEGIN_OBJECT -> readObject { readValue() }
    JsonToken.BEGIN_ARRAY -> readArray { readValue() }
    JsonToken.STRING -> nextString()
    JsonToken.NUMBER -> nextString().let { it.toIntOrNull() ?: it.toLongOrNull() ?: it.toDoubleOrNull() ?: it }
    JsonToken.BOOLEAN -> nextBoolean()
    JsonToken.NULL -> {
        nextNull()
        JSONObject.NULL
    }
    else -> skip()
}

private fun JsonReader.skip(): Nothing? {
    skipValue()
    return null
}
