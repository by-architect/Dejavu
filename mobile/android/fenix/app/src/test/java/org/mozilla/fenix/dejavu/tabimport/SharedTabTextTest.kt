/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `a browser picker can return links in data text and clip items without duplicates`() {
        val result = Intent().apply {
            data = Uri.parse("https://one.org/")
            putExtra(Intent.EXTRA_TEXT, "https://one.org/\nhttps://two.org/")
            clipData = ClipData.newRawUri("Tabs", Uri.parse("https://three.org/")).apply {
                addItem(ClipData.Item(Uri.parse("file:///local")))
            }
        }

        val links = result.pickedTabLinks { error("Unexpected stream") }

        assertEquals(listOf("https://one.org/", "https://two.org/", "https://three.org/"), links?.map { it.url })
    }

    @Test
    fun `a browser can grant access to a list of links`() {
        val list = Uri.parse("content://browser/links")
        val result = Intent().setData(list).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        val links = result.pickedTabLinks { uri ->
            assertEquals(list, uri)
            "# Tabs\r\nhttps://one.org/\r\nhttps://two.org/".byteInputStream()
        }

        assertEquals(listOf("https://one.org/", "https://two.org/"), links?.map { it.url })
    }

    @Test
    fun `a picker cannot request local files or content without a read grant`() {
        val local = Intent().setData(Uri.parse("file:///local")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val ungranted = Intent().setData(Uri.parse("content://other/file"))

        assertTrue(local.pickedTabLinks { error("Unexpected stream") }!!.isEmpty())
        assertNull(ungranted.pickedTabLinks { error("Unexpected stream") })
    }
}
