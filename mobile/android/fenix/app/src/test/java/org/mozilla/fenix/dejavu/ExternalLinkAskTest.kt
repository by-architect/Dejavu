/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu

import android.content.Intent
import androidx.core.net.toUri
import java.time.Duration
import mozilla.components.support.test.robolectric.testContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.containers.ContainerPick
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
class ExternalLinkAskTest {
    private val settings
        get() = DejavuSettings.get(testContext)

    private fun view(url: String) = Intent(Intent.ACTION_VIEW, url.toUri())

    private fun send(text: String?) = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)

    @Before
    fun setUp() {
        ExternalLinkAsk.take()
        settings.setExternalLinkAsk(true)
    }

    @After
    fun tearDown() {
        settings.setExternalLinkAsk(false)
        ExternalLinkAsk.take()
    }

    @Test
    fun `links open right away while links do not ask`() {
        settings.setExternalLinkAsk(false)
        assertFalse(ExternalLinkAsk.holds(testContext, view("https://example.com/"), private = false))
        assertNull(ExternalLinkAsk.pending.value)
    }

    @Test
    fun `a web link waits for the user to choose where it opens`() {
        val intent = view("https://example.com/page")
        assertTrue(ExternalLinkAsk.holds(testContext, intent, private = false))
        assertEquals("https://example.com/page", ExternalLinkAsk.pending.value?.dataString)

        assertEquals("https://example.com/page", ExternalLinkAsk.take()?.dataString)
        assertNull(ExternalLinkAsk.pending.value)
    }

    @Test
    fun `text shared with Dejavu asks too, unless there is none`() {
        assertTrue(ExternalLinkAsk.holds(testContext, send("look at https://example.com"), private = false))
        ExternalLinkAsk.take()
        assertFalse(ExternalLinkAsk.holds(testContext, send(" "), private = false))
    }

    @Test
    fun `private links, custom tabs and other intents never ask`() {
        assertFalse(ExternalLinkAsk.holds(testContext, view("https://example.com/"), private = true))
        val customTab = view("https://example.com/").putExtra("android.support.customtabs.extra.SESSION", null as android.os.Bundle?)
        assertFalse(ExternalLinkAsk.holds(testContext, customTab, private = false))
        assertFalse(ExternalLinkAsk.holds(testContext, view("file:///sdcard/page.html"), private = false))
        assertFalse(ExternalLinkAsk.holds(testContext, Intent(Intent.ACTION_MAIN), private = false))
        assertNull(ExternalLinkAsk.pending.value)
    }

    @Test
    fun `the place chosen for a link is used once, and not after a while`() {
        ExternalLinkChoice.set("w2", ContainerPick.Temporary)
        val choice = ExternalLinkChoice.consume()
        assertEquals("w2", choice?.workspaceId)
        assertEquals(ContainerPick.Temporary, choice?.pick)
        assertNull(ExternalLinkChoice.consume())

        ExternalLinkChoice.set("w3", null)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11))
        assertNull(ExternalLinkChoice.consume())
    }
}
