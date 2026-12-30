/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.graphics.Bitmap
import android.graphics.Color
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PageTintTest {
    private val header = 0xFFEAECF0.toInt()

    @Test
    fun `a new view uses the browser surface until first paint without saving a page tint as its default`() {
        val view = mockk<GeckoView>(relaxed = true)
        every { view.session } returns null

        view.setPageFill(Color.BLACK, initial = true)
        view.setPageFill(header)

        verify { view.setBackgroundColor(Color.BLACK) }
        verify(exactly = 1) { view.coverUntilFirstPaint(Color.BLACK) }
        verify(exactly = 0) { view.coverUntilFirstPaint(header) }
    }

    @Test
    fun `an attached session changes the unpainted area without covering the page`() {
        val view = mockk<GeckoView>(relaxed = true)
        val session = mockk<GeckoSession>(relaxed = true)
        every { view.session } returns session

        view.setPageFill(Color.BLACK, initial = true)
        view.setPageFill(header)

        verify { session.compositorController.clearColor = Color.BLACK }
        verify { session.compositorController.clearColor = header }
        verify(exactly = 0) { view.coverUntilFirstPaint(any()) }
    }

    @Test
    fun `the page's background wins over a logo crossing its top edge`() {
        val edge = edge(header, header, Color.BLACK, Color.BLACK, header, header, header)

        assertEquals(header, edge.topEdgeColor())
    }

    @Test
    fun `nearly the same colors count as one`() {
        val edge = edge(header, 0xFFEBEDF1.toInt(), 0xFFE8EAF2.toInt(), Color.RED, Color.RED)

        assertEquals(header, edge.topEdgeColor())
    }

    private fun edge(vararg colors: Int) = Bitmap.createBitmap(colors.size, 1, Bitmap.Config.ARGB_8888).apply {
        colors.forEachIndexed { x, color -> setPixel(x, 0, color) }
    }
}
