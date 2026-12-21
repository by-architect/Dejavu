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

    // Takes every link still waiting.
    private fun takeAll() = generateSequence { ExternalLinkAsk.take() }.count()

    @Before
    fun setUp() {
        takeAll()
        settings.setExternalLinkAsk(true)
    }

    @After
    fun tearDown() {
        settings.setExternalLinkAsk(false)
        takeAll()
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
    fun `links that come while one is asked about wait their turn`() {
        assertTrue(ExternalLinkAsk.holds(testContext, view("https://a.example/"), private = false))
        assertTrue(ExternalLinkAsk.holds(testContext, view("https://b.example/"), private = false))

        assertEquals("https://a.example/", ExternalLinkAsk.pending.value?.dataString)
        assertEquals("https://a.example/", ExternalLinkAsk.take()?.dataString)
        assertEquals("https://b.example/", ExternalLinkAsk.pending.value?.dataString)
        assertEquals("https://b.example/", ExternalLinkAsk.take()?.dataString)
        assertNull(ExternalLinkAsk.pending.value)
    }

    @Test
    fun `website shortcuts of the home screen never ask`() {
        val shortcut = view("https://example.com/").addCategory("mozilla.components.pwa.category.SHORTCUT")
        assertFalse(ExternalLinkAsk.holds(testContext, shortcut, private = false))
        assertNull(ExternalLinkAsk.pending.value)
    }

    @Test
    fun `addresses that cannot open from another app open nothing`() {
        listOf("javascript:alert(1)", "data:text/html,x", "about:config", "mailto:a@b.example", "file:///sdcard/a.html")
            .forEach { assertTrue(it, ExternalLinkAsk.opensNothing(view(it), "fenix-dev")) }
        listOf("https://example.com/", "HTTP://example.com/", "content://media/downloads/1", "fenix-dev://home")
            .forEach { assertFalse(it, ExternalLinkAsk.opensNothing(view(it), "fenix-dev")) }
        assertFalse(ExternalLinkAsk.opensNothing(send("javascript:alert(1)"), "fenix-dev"))
        assertFalse(ExternalLinkAsk.opensNothing(Intent(Intent.ACTION_VIEW), "fenix-dev"))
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
