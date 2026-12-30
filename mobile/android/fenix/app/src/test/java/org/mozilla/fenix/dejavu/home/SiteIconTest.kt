/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import android.graphics.Bitmap
import android.graphics.Color
import android.view.View.MeasureSpec
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.view.drawToBitmap
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SiteIconTest {
    @Test
    fun `a square site icon keeps the detail near its corners`() {
        val pixels = renderIcon(createBitmap(32, 32).apply { eraseColor(Color.RED) })
        assertEquals(Color.RED, pixels[pixels.width / 10, pixels.height / 10])
    }

    @Test
    fun `a wide site icon fits without cropping`() {
        val icon = createBitmap(32, 16)
        icon.eraseColor(Color.BLUE)
        for (y in 0 until icon.height) {
            for (x in 0 until icon.width / 4) {
                icon.setPixel(x, y, Color.RED)
                icon.setPixel(icon.width - 1 - x, y, Color.GREEN)
            }
        }
        val pixels = renderIcon(icon)
        assertEquals(Color.RED, pixels[pixels.width / 10, pixels.height / 2])
        assertEquals(Color.GREEN, pixels[pixels.width * 9 / 10, pixels.height / 2])
    }

    private fun renderIcon(bitmap: Bitmap): Bitmap =
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val view = ComposeView(activity)
            view.setContent { SiteIcon(url = "https://example.org", size = 32.dp, icon = bitmap) }
            activity.setContentView(view)
            val spec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            view.measure(spec, spec)
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            view.drawToBitmap()
        }
}
