/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import android.net.Uri
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipFile
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.browser.state.state.extension.WebExtensionPromptRequest
import mozilla.components.concept.engine.webextension.InstallationMethod
import mozilla.components.feature.addons.Addon
import mozilla.components.feature.addons.AddonManager
import mozilla.components.lib.state.ext.flow
import mozilla.components.support.base.log.logger.Logger
import org.json.JSONObject
import org.mozilla.fenix.ext.components

internal data class BackupExtension(val id: String, val version: String, val disabled: Boolean) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("version", version).put("disabled", disabled)

    fun packageFile(profile: File): File {
        require(validId(id))
        return File(profile, "extensions/$id.xpi")
    }

    companion object {
        fun validId(id: String) = id.isNotBlank() && id.length <= MAX_ID_LENGTH &&
            id.none { it == '/' || it == '\\' || it.isISOControl() } && id != ".." && id != "."

        private const val MAX_ID_LENGTH = 255
    }
}

internal object ExtensionBackup {
    const val DATABASE = "extensions.json"
    private const val MAX_MANIFEST_SIZE = 1024L * 1024
    private const val PROMPT_TIMEOUT_MS = 180_000L
    private const val POST_INSTALL_TIMEOUT_MS = 2_000L
    private const val STATE_CHANGE_TIMEOUT_MS = 10_000L

    fun collect(profile: File?): List<BackupExtension> {
        if (profile == null) return emptyList()
        val database = File(profile, DATABASE).takeIf { it.isFile } ?: return emptyList()
        return JSONObject(database.readText()).getJSONArray("addons").objectList().mapNotNull { item ->
            val id = item.text("id") ?: return@mapNotNull null
            val version = item.text("version") ?: return@mapNotNull null
            val portable = item.optString("location") == "app-profile" && item.optString("type") == "extension" &&
                !item.optBoolean("hidden") && BackupExtension.validId(id)
            if (!portable) return@mapNotNull null
            BackupExtension(id, version, item.optBoolean("userDisabled")).takeIf { it.packageFile(profile).isFile }
        }.distinctBy { it.id }.sortedBy { it.id }
    }

    /** Reject incomplete lists. Package numbers refer to the original positions. */
    fun read(root: JSONObject): List<BackupExtension>? {
        if (!root.has("extensions")) return emptyList()
        val items = root.optJSONArray("extensions")?.takeIf { it.length() <= BackupZip.MAX_EXTENSIONS } ?: return null
        val ids = mutableSetOf<String>()
        return items.objectList().mapNotNull { item ->
            val id = item.opt("id") as? String ?: return@mapNotNull null
            val version = item.opt("version") as? String ?: return@mapNotNull null
            val disabled = item.opt("disabled") as? Boolean ?: return@mapNotNull null
            if (!BackupExtension.validId(id) || !ids.add(id) || version.isBlank()) return@mapNotNull null
            BackupExtension(id, version, disabled)
        }.takeIf { it.size == items.length() }
    }

    fun files(profile: File?, extensions: List<BackupExtension>): List<File> =
        extensions.map { extension ->
            val file = extension.packageFile(checkNotNull(profile))
            check(matches(extension, file))
            file
        }

    fun stage(context: Context, open: () -> InputStream, extensions: List<BackupExtension>): Packages {
        if (extensions.isEmpty()) return Packages(null, emptyList())
        val directory = File(context.cacheDir, "extension-restore-" + UUID.randomUUID())
        check(directory.mkdir())
        return runCatching {
            val files = extensions.indices.map { File(directory, "$it.xpi") }
            open().use { BackupZip.readExtensions(it, files) }
            val packages = extensions.zip(files)
            check(packages.all { (extension, file) -> matches(extension, file) })
            Packages(directory, packages)
        }.onFailure { directory.deleteRecursively() }.getOrThrow()
    }

    class Packages(
        private val directory: File?,
        private val packages: List<Pair<BackupExtension, File>>,
    ) : Closeable {
        suspend fun install(context: Context): Boolean = withContext(Dispatchers.Main) {
            var complete = true
            for ((extension, file) in packages) {
                val restored = withTimeoutOrNull(PROMPT_TIMEOUT_MS) {
                    restoreOne(context.components.addonManager, extension, file) { awaitConfirmation(context, it) }
                } ?: return@withContext false
                if (!restored) complete = false
            }
            complete
        }

        override fun close() {
            directory?.deleteRecursively()
        }
    }

    /** For signed extensions without an explicit manifest id, Gecko determines the id from the signature. */
    fun matches(extension: BackupExtension, file: File): Boolean = ZipFile(file).use { zip ->
        val entry = zip.getEntry("manifest.json") ?: return@use false
        val bytes = zip.getInputStream(entry).use { BackupZip.readLimited(it, MAX_MANIFEST_SIZE) } ?: return@use false
        val manifest = JSONObject(bytes.toString(Charsets.UTF_8))
        val settings = manifest.optJSONObject("browser_specific_settings") ?: manifest.optJSONObject("applications")
        val declaredId = settings?.optJSONObject("gecko")?.text("id")
        manifest.text("version") == extension.version && (declaredId == null || declaredId == extension.id)
    }

    internal suspend fun restoreOne(
        manager: AddonManager,
        extension: BackupExtension,
        file: File,
        onInstalled: suspend (String) -> Unit,
    ): Boolean {
        if (manager.getAddonByID(extension.id) != null) return true
        val addon = install(manager, file)?.takeIf {
            it.id == extension.id && it.installedState?.id == extension.id
        } ?: return false
        val restored = !extension.disabled || disableOrRemove(manager, addon)
        onInstalled(addon.id)
        return restored
    }

    private suspend fun awaitConfirmation(context: Context, id: String) {
        val store = context.components.core.store
        // Firefox has one prompt slot. Let the user finish the installation dialog before the next install or restart.
        val shown = withTimeoutOrNull(POST_INSTALL_TIMEOUT_MS) {
            store.flow().first { state ->
                val prompt = state.webExtensionPromptRequest
                prompt is WebExtensionPromptRequest.AfterInstallation.PostInstallation && prompt.extension.id == id
            }
        }
        if (shown != null) store.flow().first { it.webExtensionPromptRequest != shown.webExtensionPromptRequest }
    }

    private suspend fun install(manager: AddonManager, file: File): Addon? =
        suspendCancellableCoroutine { continuation ->
            val operation = manager.installAddon(
                url = Uri.fromFile(file).toString(),
                installationMethod = InstallationMethod.FROM_FILE,
                onSuccess = { continuation.resume(it) },
                onError = { continuation.resume(null) },
            )
            continuation.invokeOnCancellation { operation.cancel() }
        }

    // A prompt timeout must not interrupt disabling a newly installed extension or rolling back that install.
    private suspend fun disableOrRemove(manager: AddonManager, addon: Addon): Boolean = withContext(NonCancellable) {
        val disabled = runCatching {
            withTimeoutOrNull(STATE_CHANGE_TIMEOUT_MS) { disable(manager, addon) }
        }.getOrNull() == true
        if (!disabled) {
            val removed = withTimeoutOrNull(STATE_CHANGE_TIMEOUT_MS) {
                suspendCancellableCoroutine<Boolean> { continuation ->
                    manager.uninstallAddon(
                        addon,
                        onSuccess = { continuation.resume(true) },
                        onError = { _, _ -> continuation.resume(false) },
                    )
                }
            }
            if (removed != true) Logger.warn("Could not remove an extension that failed to disable during restore")
        }
        disabled
    }

    private suspend fun disable(manager: AddonManager, addon: Addon): Boolean =
        suspendCancellableCoroutine { continuation ->
            manager.disableAddon(
                addon,
                onSuccess = { continuation.resume(it.installedState?.enabled == false) },
                onError = { continuation.resume(false) },
            )
        }
}
