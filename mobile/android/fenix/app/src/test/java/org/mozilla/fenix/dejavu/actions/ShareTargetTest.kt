/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.actions

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ShareTargetTest {
    private val whatsApp = CustomAction.shareAction(
        id = "a",
        name = "WhatsApp: Alice",
        target = ShareTarget("com.whatsapp", "com.whatsapp.contact.picker.ContactPicker", "+905321234567"),
    )

    @Test
    fun `the WhatsApp shortcut opens its share screen with the selected links together`() {
        val app = RuntimeEnvironment.getApplication()
        val screen = ComponentName("com.whatsapp", "com.whatsapp.Picker")
        val packages = shadowOf(app.packageManager)
        packages.addActivityIfNotPresent(screen)
        packages.addIntentFilterForActivity(
            screen,
            IntentFilter(Intent.ACTION_SEND).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("text/plain")
            },
        )
        val links = listOf("https://one.example/" to "One", "" to "", "https://two.example/" to "Two")

        assertNull(ShareActionRunner.run(app, ShareTarget.WhatsApp, "WhatsApp", links))
        val share = shadowOf(app).nextStartedActivity
        assertEquals(screen, share.component)
        assertEquals(Intent.ACTION_SEND, share.action)
        assertEquals("https://one.example/\nhttps://two.example/", share.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun `missing WhatsApp reports the problem without sending links to another app`() {
        val app = RuntimeEnvironment.getApplication()
        val links = listOf("https://one.example/" to "One")

        val error = ShareActionRunner.run(app, ShareTarget.WhatsApp, "WhatsApp", links)

        assertEquals(app.getString(R.string.dejavu_share_action_not_installed, "WhatsApp"), error)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `a share action comes back from its JSON`() {
        assertEquals(whatsApp, CustomAction.fromJson(JSONObject(whatsApp.toJson().toString())))
    }

    @Test
    fun `a share action keeps an empty request for older versions`() {
        val json = whatsApp.toJson()
        assertEquals("GET", json.getString("method"))
        assertEquals("", json.getString("url"))
        assertEquals(0, json.getJSONArray("headers").length())
        assertEquals("", json.getString("body"))
    }

    @Test
    fun `an action saved before share actions sends a request`() {
        val json = JSONObject(
            """{"id":"b","name":"Karakeep","method":"POST","url":"https://example.com","headers":[],"body":"{}"}""",
        )
        assertNull(CustomAction.fromJson(json)?.share)
    }

    @Test
    fun `phone numbers keep only their digits after a plus`() {
        assertEquals("+15551234567", RecipientKind.PHONE.normalize(" +1 (555) 123-4567 "))
        assertTrue(RecipientKind.PHONE.isValid("+1 (555) 123-4567"))
        assertFalse(RecipientKind.PHONE.isValid("call me"))
    }

    @Test
    fun `usernames drop their at sign and the link they were copied from`() {
        assertEquals("alice", RecipientKind.USERNAME.normalize("@alice"))
        assertEquals("alice", RecipientKind.USERNAME.normalize("https://t.me/alice"))
        assertFalse(RecipientKind.USERNAME.isValid("alice smith"))
    }

    @Test
    fun `email addresses need an at sign between two parts`() {
        assertTrue(RecipientKind.EMAIL.isValid("bob@example.com"))
        assertFalse(RecipientKind.EMAIL.isValid("bob"))
        assertFalse(RecipientKind.EMAIL.isValid("@example.com"))
    }
}
