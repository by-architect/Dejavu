/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SharedTabTextTest {
    @Test
    fun `sharing one text block uses the links once even if Android also put it in clip data`() {
        val text = "https://one.org/\n\nhttps://two.org/"
        val share = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_TEXT, text)
            clipData = ClipData.newPlainText("Tabs", text)
        }

        assertEquals(text, share.sharedTabText())
    }

    @Test
    fun `an app can send tabs as separate items`() {
        val urls = arrayListOf("https://one.org/", "https://two.org/")
        val share = Intent(Intent.ACTION_SEND_MULTIPLE).putStringArrayListExtra(Intent.EXTRA_TEXT, urls)

        assertEquals(urls.joinToString("\n"), share.sharedTabText())
    }

    @Test
    fun `clipboard and share fallback read web links without opening content streams`() {
        val clip = ClipData.newPlainText("Tabs", "https://one.org/").apply {
            addItem(ClipData.Item(Uri.parse("https://two.org/")))
            addItem(ClipData.Item(Uri.parse("content://other/file")))
        }
        val share = Intent(Intent.ACTION_SEND_MULTIPLE).apply { clipData = clip }

        assertEquals(clip.linksText(), share.sharedTabText())
        val links = BrowserLinks.fromText(clip.linksText())
        assertEquals(listOf("https://one.org/", "https://two.org/"), links.map { it.url })
    }

    @Test
    fun `other actions do not trigger a tab import`() {
        val intent = Intent(Intent.ACTION_VIEW).putExtra(Intent.EXTRA_TEXT, "https://one.org/")

        assertEquals("", intent.sharedTabText())
    }
}
