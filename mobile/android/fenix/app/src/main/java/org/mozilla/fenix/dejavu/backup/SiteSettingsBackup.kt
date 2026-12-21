/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import mozilla.components.browser.engine.gecko.await
import mozilla.components.concept.engine.permission.SitePermissions
import mozilla.components.concept.engine.permission.SitePermissions.AutoplayStatus
import mozilla.components.concept.engine.permission.SitePermissions.Status
import mozilla.components.feature.sitepermissions.OnDiskSitePermissionsStorage
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.fenix.ext.components
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission

/**
 * What the sites were allowed or denied, as a backup holds it. Firefox keeps it in two places, like Firefox's own
 * backup copies permissions.sqlite: Gecko keeps what pages ask through it, like location, notifications, autoplay,
 * storage and the sites tracking protection is off for, see [ContentPermission]; the rest, like camera and microphone,
 * is in a database of its own, see [OnDiskSitePermissionsStorage]. Private tabs keep none.
 *
 * @param sites The sites of the database, with what they were allowed or denied.
 * @param gecko What Gecko keeps, as GeckoView writes it, see [ContentPermission.toJson].
 */
internal class SiteSettings(sites: List<SitePermissions>, gecko: List<JSONObject>) {
    // Extension origins contain a profile-specific UUID. Filter them from old backups as well.
    val sites = sites.filterNot { it.origin.isExtensionOrigin() }
    val gecko = gecko.filterNot {
        it.optBoolean("privateMode") ||
            it.optString("uri").isExtensionOrigin() ||
            it.optString("thirdPartyOrigin").isExtensionOrigin()
    }

    val isEmpty: Boolean
        get() = sites.isEmpty() && gecko.isEmpty()

    fun forContainers(containers: List<BackupContainer>): SiteSettings {
        val saved = containers.map { it.contextId }.toSet()
        val permissions = gecko.filter { it.isNull("contextId") || it.optString("contextId") in saved }
        return if (permissions.size == gecko.size) this else SiteSettings(sites, permissions)
    }

    private fun String.isExtensionOrigin() = startsWith("moz-extension:", ignoreCase = true)
}

/** Reads and restores [SiteSettings]. Restoring adds the backup's to the ones on this phone, or changes them. */
internal object SiteSettingsBackup {
    suspend fun collect(context: Context): SiteSettings {
        val sites = withContext(Dispatchers.IO) { runCatching { onDisk(context).all() }.getOrDefault(emptyList()) }
        val gecko = withContext(Dispatchers.Main) {
            runCatching { context.components.core.geckoRuntime.storageController.allPermissions.await() }
                .getOrNull()
                .orEmpty()
                .mapNotNull { runCatching { it.toJson() }.getOrNull() }
        }
        return SiteSettings(sites, gecko)
    }

    /** Puts [settings] in place, the database first, as Gecko takes its part in the background. */
    suspend fun restore(context: Context, settings: SiteSettings): Boolean {
        val storage = onDisk(context)
        val sitesRestored = withContext(Dispatchers.IO) {
            settings.sites.map { site ->
                runCatching {
                    if (storage.findSitePermissionsBy(site.origin, private = false) != null) {
                        storage.update(site, private = false)
                    } else {
                        storage.save(site, request = null, private = false)
                    }
                }.isSuccess
            }.all { it }
        }
        val geckoRestored = withContext(Dispatchers.Main) {
            val controller = context.components.core.geckoRuntime.storageController
            settings.gecko.map { json ->
                runCatching {
                    val permission = checkNotNull(ContentPermission.fromJson(json))
                    if (!permission.privateMode) controller.setPermission(permission, permission.value)
                }.isSuccess
            }.all { it }
        }
        return sitesRestored && geckoRestored
    }

    private fun onDisk(context: Context) = OnDiskSitePermissionsStorage(
        context.applicationContext,
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )
}

/** Writes and reads [SiteSettings] in backup.json. */
internal object SiteSettingsJson {
    fun write(settings: SiteSettings): JSONObject = JSONObject()
        .put("sites", JSONArray(settings.sites.map(::siteJson)))
        .put("gecko", JSONArray(settings.gecko))

    fun read(json: JSONObject): SiteSettings = SiteSettings(
        sites = json.optJSONArray("sites").objectList().mapNotNull(::siteOf),
        gecko = json.optJSONArray("gecko").objectList().filter { it.has("principal") && it.has("perm") },
    )

    private fun siteJson(site: SitePermissions) = JSONObject()
        .put("origin", site.origin)
        .put("location", site.location.name)
        .put("notification", site.notification.name)
        .put("microphone", site.microphone.name)
        .put("camera", site.camera.name)
        .put("bluetooth", site.bluetooth.name)
        .put("localStorage", site.localStorage.name)
        .put("autoplayAudible", site.autoplayAudible.name)
        .put("autoplayInaudible", site.autoplayInaudible.name)
        .put("mediaKeySystemAccess", site.mediaKeySystemAccess.name)
        .put("crossOriginStorageAccess", site.crossOriginStorageAccess.name)
        .put("localDeviceAccess", site.localDeviceAccess.name)
        .put("localNetworkAccess", site.localNetworkAccess.name)
        .put("savedAt", site.savedAt)

    private fun siteOf(json: JSONObject): SitePermissions? {
        val origin = json.text("origin") ?: return null
        fun status(key: String) = Status.entries.firstOrNull { it.name == json.optString(key) } ?: Status.NO_DECISION
        fun autoplay(key: String, default: AutoplayStatus) =
            AutoplayStatus.entries.firstOrNull { it.name == json.optString(key) } ?: default
        return SitePermissions(
            origin = origin,
            location = status("location"),
            notification = status("notification"),
            microphone = status("microphone"),
            camera = status("camera"),
            bluetooth = status("bluetooth"),
            localStorage = status("localStorage"),
            autoplayAudible = autoplay("autoplayAudible", AutoplayStatus.BLOCKED),
            autoplayInaudible = autoplay("autoplayInaudible", AutoplayStatus.ALLOWED),
            mediaKeySystemAccess = status("mediaKeySystemAccess"),
            crossOriginStorageAccess = status("crossOriginStorageAccess"),
            localDeviceAccess = status("localDeviceAccess"),
            localNetworkAccess = status("localNetworkAccess"),
            savedAt = json.optLong("savedAt", System.currentTimeMillis()),
        )
    }
}
