/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import java.io.File
import mozilla.components.support.base.log.logger.Logger
import org.json.JSONObject

/**
 * The prefs of about:config the user changed, which Gecko keeps in prefs.js in its profile folder as lines like
 * `user_pref("name", value);`, with a value that is true or false, a whole number, or a string.
 */
internal object PrefsJs {
    private const val PREFIX = "user_pref("

    /** The prefs of [text], a prefs.js, by name; lines it cannot read are skipped, as Gecko does. */
    fun parse(text: String): Map<String, Any> {
        val prefs = LinkedHashMap<String, Any>()
        text.lineSequence().forEach { line -> parseLine(line)?.let { (name, value) -> prefs[name] = value } }
        return prefs
    }

    /** The name and value of [line], or `null` when it is no `user_pref` line. */
    fun parseLine(line: String): Pair<String, Any>? {
        val trimmed = line.trim()
        if (!trimmed.startsWith(PREFIX)) return null
        val reader = Reader(trimmed, PREFIX.length)
        reader.skipSpaces()
        val name = reader.string() ?: return null
        reader.skipSpaces()
        if (!reader.take(',')) return null
        reader.skipSpaces()
        val value = reader.value() ?: return null
        reader.skipSpaces()
        if (!reader.take(')')) return null
        reader.skipSpaces()
        if (!reader.take(';')) return null
        return name to value
    }

    /** The prefs.js line of the pref [name] with [value], a Boolean, an Int or a String; `null` for other values. */
    fun line(name: String, value: Any): String? {
        val literal = when (value) {
            is Boolean -> value.toString()
            is Int -> value.toString()
            is String -> quote(value)
            else -> return null
        }
        return "$PREFIX${quote(name)}, $literal);"
    }

    /**
     * [text], a prefs.js, with the user's prefs replaced by [prefs]: the lines of the prefs [isDeviceKey] keeps for
     * this phone stay, every other `user_pref` line goes, and [prefs] are added, by name.
     */
    fun replaceUserPrefs(text: String, prefs: Map<String, Any>, isDeviceKey: (String) -> Boolean): String {
        val kept = text.lines().filter { line ->
            val name = parseLine(line)?.first
            name == null || isDeviceKey(name)
        }.dropLastWhile { it.isBlank() }
        val added = prefs.filterKeys { !isDeviceKey(it) }.toSortedMap()
            .mapNotNull { (name, value) -> line(name, value) }
        val head = kept.ifEmpty { PREAMBLE.lines() }
        return (head + added).joinToString("\n", postfix = "\n")
    }

    // Gecko writes the escapes of backslashes, quotes and line breaks, and reads those of \x and \u too.
    private fun quote(text: String): String = buildString {
        append('"')
        text.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(char)
            }
        }
        append('"')
    }

    private class Reader(val text: String, var at: Int) {
        fun skipSpaces() {
            while (at < text.length && text[at].isWhitespace()) at++
        }

        fun take(char: Char): Boolean = (at < text.length && text[at] == char).also { if (it) at++ }

        fun value(): Any? = when {
            at >= text.length -> null
            text[at] == '"' || text[at] == '\'' -> string()
            text.startsWith("true", at) -> true.also { at += "true".length }
            text.startsWith("false", at) -> false.also { at += "false".length }
            else -> number()
        }

        fun number(): Int? {
            val start = at
            if (at < text.length && (text[at] == '-' || text[at] == '+')) at++
            while (at < text.length && text[at].isDigit()) at++
            return text.substring(start, at).toIntOrNull()
        }

        @Suppress("CyclomaticComplexMethod", "ReturnCount")
        fun string(): String? {
            if (at >= text.length) return null
            val quote = text[at]
            if (quote != '"' && quote != '\'') return null
            at++
            val out = StringBuilder()
            while (at < text.length) {
                val char = text[at++]
                when {
                    char == quote -> return out.toString()
                    char != '\\' -> out.append(char)
                    at >= text.length -> return null
                    else -> when (val escaped = text[at++]) {
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        'x' -> out.append(hex(2)?.toChar() ?: return null)
                        'u' -> out.append(hex(4)?.toChar() ?: return null)
                        else -> out.append(escaped)
                    }
                }
            }
            return null
        }

        private fun hex(digits: Int): Int? {
            if (at + digits > text.length) return null
            return text.substring(at, at + digits).toIntOrNull(HEX)?.also { at += digits }
        }
    }

    private const val HEX = 16

    // What Gecko writes at the top of a prefs.js it makes.
    private const val PREAMBLE = "// Mozilla User Preferences\n\n" +
        "// DO NOT EDIT THIS FILE.\n" +
        "//\n" +
        "// If you make changes to this file while the application is running,\n" +
        "// the changes will be overwritten when the application exits.\n" +
        "//\n" +
        "// To change a preference value, you can either:\n" +
        "// - modify it via the UI (e.g. via about:config in the browser); or\n" +
        "// - set it within a user.js file in your profile.\n"
}

/**
 * The prefs of about:config the user changed, as a backup holds them. Gecko keeps in prefs.js the state of this install
 * too, like when it last looked for updates, its ids and its caches, which a backup leaves out, see [isDeviceKey]; the
 * prefs Dejavu itself sets each time it starts are set again then, so they need no care.
 *
 * Restoring them cannot change prefs.js while Gecko runs, as Gecko writes its own over it. So the prefs wait in a file
 * of their own and go into prefs.js the next time Dejavu starts, before Gecko does, see [applyPending].
 */
internal object GeckoPrefs {
    private val logger = Logger("GeckoPrefs")
    private const val PENDING_FILE = "dejavu_backup_pending_gecko_prefs.json"

    // Like Firefox's own backup, which leaves out its ids and the state of its studies, Dejavu leaves out what Gecko
    // keeps about this install.
    private val DEVICE_PREFIXES = listOf(
        "app.normandy.", "app.update.", "browser.laterrun.", "browser.migration.", "browser.region.",
        "browser.safebrowsing.provider.", "browser.sessionstore.upgradeBackup.", "browser.startup.homepage_override.",
        "captchadetection.", "datareporting.", "distribution.", "doh-rollout.", "dom.push.", "extensions.blocklist.",
        "extensions.getAddons.", "extensions.installedDistroAddon.", "extensions.lastApp",
        "extensions.lastPlatformVersion",
        "extensions.webextensions.ExtensionStorageIDB.migrated.", "gecko.handlerService.", "gfx-shader-check.",
        "gfx.blacklist.", "gfx.blocklist.", "gfxinfo.", "identity.fxaccounts.", "media.gmp-", "media.gmp.",
        "messaging-system.", "nimbus.", "security.remote_settings.", "services.settings.", "services.sync.",
        "storage.vacuum.last.", "toolkit.startup.", "toolkit.telemetry.",
    )

    private val DEVICE_NAMES = setOf(
        "browser.search.region",
        "extensions.databaseSchema",
        "extensions.pendingOperations",
        "extensions.signatureCheckpoint",
        "extensions.systemAddonSet",
        "extensions.webextensions.uuids",
        "idle.lastDailyNotification",
        "pdfjs.enabledCache.state",
        "pdfjs.migrationVersion",
        "places.database.lastMaintenance",
        "places.history.expiration.transient_current_max_pages",
    )

    private val DEVICE_PATTERNS = listOf(
        "(?i)last_?check", "(?i)last_?update", "(?i)next_?update", "(?i)last_?success", "(?i)last_?run",
        "(?i)last_?purge", "(?i)last_?migrate", "(?i)last_?epoch", "(?i)hasMigrated", "(?i)migrated",
        "(?i)migration_?version", "(?i)timestamp", "(?i)date_in_", "(?i)client_?id", "(?i)user_?id",
        "(?i)build_?id", "(?i)uuid",
    ).map(::Regex)

    /** Whether the pref [name] belongs to this install rather than to the user. */
    fun isDeviceKey(name: String): Boolean {
        if (name == "dom.push.enabled" || name == "dom.push.connection.enabled") return false
        return name in DEVICE_NAMES || DEVICE_PREFIXES.any(name::startsWith) ||
            DEVICE_PATTERNS.any { it.containsMatchIn(name) }
    }

    /** Gecko's profile folder, as profiles.ini names the default profile, or `null` before Gecko made one. */
    fun profileDir(context: Context): File? {
        val root = File(context.filesDir, "mozilla")
        val ini = File(root, "profiles.ini").takeIf { it.isFile }?.readText() ?: return null
        val sections = ini.split(Regex("(?m)^\\[")).map { section ->
            section.lines().mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 } }
                .associate { (key, value) -> key.trim() to value.trim() }
        }
        val profile = sections.firstOrNull { it["Default"] == "1" && it["Path"] != null }
            ?: sections.firstOrNull { it["Path"] != null }
            ?: return null
        val path = profile.getValue("Path")
        val dir = if (profile["IsRelative"] == "0") File(path) else File(root, path)
        return dir.takeIf { it.isDirectory }
    }

    /** The prefs of about:config the user changed, but those of this install; none before Gecko made a profile. */
    fun read(context: Context): Map<String, Any> {
        val file = profileDir(context)?.let { File(it, PREFS_FILE) }?.takeIf { it.isFile } ?: return emptyMap()
        return runCatching { PrefsJs.parse(file.readText()) }.getOrDefault(emptyMap()).filterKeys { !isDeviceKey(it) }
    }

    fun hasPendingRestore(context: Context): Boolean = File(context.filesDir, PENDING_FILE).isFile

    /** Keeps [prefs] to put in place of the user's prefs the next time Dejavu starts, see [applyPending]. */
    fun restoreAtNextStart(context: Context, prefs: Map<String, Any>) {
        val json = JSONObject().apply { prefs.forEach { (name, value) -> put(name, value) } }
        writeAtomically(File(context.filesDir, PENDING_FILE), json.toString())
    }

    /**
     * Puts the prefs a restore left in place of the user's prefs in prefs.js. Runs as Dejavu starts, before Gecko reads
     * prefs.js. Without a profile yet, they wait for the next start.
     */
    fun applyPending(context: Context) {
        val pending = File(context.filesDir, PENDING_FILE).takeIf { it.isFile } ?: return
        runCatching {
            val dir = profileDir(context) ?: return
            val json = JSONObject(pending.readText())
            val prefs = json.keys().asSequence().mapNotNull { name -> prefValue(json.opt(name))?.let { name to it } }
                .toMap()
            val file = File(dir, PREFS_FILE)
            val current = if (file.isFile) file.readText() else ""
            writeAtomically(file, PrefsJs.replaceUserPrefs(current, prefs, ::isDeviceKey))
            pending.delete()
        }.onFailure { logger.warn("Restoring the prefs of about:config failed", it) }
    }

    /** [value] as a pref holds it: a Boolean, an Int or a String; `null` for anything else. */
    private fun prefValue(value: Any?): Any? = when (value) {
        is Boolean -> value
        is String -> value
        is Number -> value.toInt()
        else -> null
    }

    private fun writeAtomically(file: File, text: String) {
        val partial = File(file.parentFile, file.name + ".part")
        partial.writeText(text)
        check(partial.renameTo(file)) { "Could not replace ${file.name}" }
    }

    const val PREFS_FILE = "prefs.js"
}
