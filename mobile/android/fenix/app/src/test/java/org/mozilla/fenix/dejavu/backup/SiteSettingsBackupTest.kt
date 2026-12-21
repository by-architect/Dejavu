/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import mozilla.components.browser.state.state.ContainerState
import mozilla.components.concept.engine.permission.SitePermissions
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.containers.ContainerColor
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SiteSettingsBackupTest {
    private val site = "http://127.0.0.1:18761/"
    private val extension = "moz-extension://83f5aba6-82aa-4bd3-ab04-1b2adfcabbe9/"

    private fun permission(
        uri: String = site,
        contextId: String? = null,
        attributes: String? = null,
        type: String = "persistent-storage",
        value: Int = ContentPermission.VALUE_ALLOW,
    ): JSONObject {
        val origin = JSONObject().put("0", uri).put("2", attributes)
        return JSONObject()
            .put("principal", JSONObject().put("1", origin).toString())
            .put("contextId", contextId ?: JSONObject.NULL)
            .put("uri", uri)
            .put("perm", type)
            .put("value", value)
            .put("thirdPartyOrigin", JSONObject.NULL)
            .put("privateMode", false)
    }

    @Test
    fun `default Personal and Work autoplay permissions retain their distinct principals`() {
        val records = listOf(
            null to null,
            "builtin-1" to "^geckoViewUserContextId=gvctx6275696c74696e2d31",
            "builtin-2" to "^geckoViewUserContextId=gvctx6275696c74696e2d32",
        ).flatMap { (id, attributes) ->
            listOf(
                permission(site, id, attributes, "autoplay-media-audible", ContentPermission.VALUE_DENY),
                permission(site, id, attributes, "autoplay-media-inaudible", ContentPermission.VALUE_ALLOW),
            )
        }
        val oldBackup = JSONObject().put("gecko", JSONArray(records + permission(extension)))
        val restored = SiteSettingsJson.read(oldBackup).gecko

        assertEquals(6, restored.size)
        records.zip(restored).forEach { (expected, json) ->
            val permission = checkNotNull(ContentPermission.fromJson(json))
            val roundTrip = checkNotNull(ContentPermission.fromJson(permission.toJson()))
            assertEquals(expected.text("contextId"), roundTrip.contextId)
            assertEquals(expected.getString("principal"), roundTrip.toJson().getString("principal"))
            assertEquals(expected.getString("perm"), roundTrip.toJson().getString("perm"))
            assertEquals(expected.getInt("value"), roundTrip.value)
        }
    }

    @Test
    fun `permission context IDs are read literally even if they resemble encoded IDs`() {
        listOf("", "1", "gvctx6162", "旅行 🧳").forEach { id ->
            val restored = checkNotNull(ContentPermission.fromJson(permission(contextId = id)))
            assertEquals(id, restored.contextId)
            assertEquals(id, restored.toJson().getString("contextId"))
        }
    }

    @Test
    fun `site permissions for temporary or removed containers stay out of backups`() {
        val personal = BackupContainer("builtin-1", "Personal", ContainerColor.BLUE, ContainerState.Icon.FINGERPRINT)
        val regular = permission()
        val saved = permission(contextId = personal.contextId)
        val temporary = permission(contextId = "temporary")
        val settings = SiteSettings(emptyList(), listOf(regular, saved, temporary))

        assertEquals(listOf(regular, saved), settings.forContainers(listOf(personal)).gecko)
        assertEquals(listOf(regular), settings.forContainers(emptyList()).gecko)
    }

    @Test
    fun `private and profile specific origins are omitted from new and existing backups`() {
        val gecko = listOf(
            permission(extension),
            permission().put("privateMode", true),
            permission(type = "storage-access").put("thirdPartyOrigin", extension),
        )
        val settings = SiteSettings(listOf(SitePermissions(origin = extension, savedAt = 42)), gecko)
        val written = SiteSettingsJson.write(settings)
        assertEquals(0, written.getJSONArray("gecko").length())
        assertEquals(0, written.getJSONArray("sites").length())

        val oldBackup = JSONObject()
            .put("gecko", JSONArray(gecko))
            .put("sites", JSONArray().put(JSONObject().put("origin", extension)))
        assertTrue(SiteSettingsJson.read(oldBackup).isEmpty)
    }
}
