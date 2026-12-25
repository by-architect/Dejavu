/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeShadesTest {
    private val light = Color(0xFFF6F6F6)
    private val dark = Color(0xFF1B1B1B)
    private val gray = Color(0xFF96979D)

    @Test
    fun `the wallpaper tint and intensity affect the control colors`() {
        val picture = listOf(0xFF26272F.toInt())
        val clear = wallpaperBase(picture, listOf(light), 0.15f, light)
        val pale = wallpaperBase(picture, listOf(light), 0.55f, light)

        assertTrue(pale.luminance() > clear.luminance())
        assertNotEquals(shades(clear).control, shades(pale).control)
        assertEquals(light, wallpaperBase(emptyList(), listOf(light), 0.6f, light))
    }

    @Test
    fun `controls keep the wallpaper colors after the veil is applied`() {
        val picture = listOf(0xFF116679.toInt(), 0xFF116645.toInt())
        val base = wallpaperBase(picture, listOf(dark, dark), 0.25f, dark)
        val control = shades(base, dark, light).control

        assertTrue(control.green > control.blue)
        assertTrue(control.blue > control.red)
    }

    @Test
    fun `gray and white wallpapers get distinct shades in the same light theme`() {
        val onGray = shades(gray).control.compositeOver(gray)
        val onWhite = shades(Color.White).control.compositeOver(Color.White)

        assertTrue(onGray.luminance() in gray.luminance()..0.5f)
        assertTrue(onWhite.luminance() in 0.7f..0.9f)
    }

    @Test
    fun `the OLED workspace and pinned area stay pure black with distinct controls`() {
        val shades = shades(Color.Black, Color.Black, Color(0xFFD1D1D1))
        val panel = shades.workspace.compositeOver(Color.Black)
        assertEquals(Color.Black, panel)
        assertEquals(Color.Black, shades.pinned.compositeOver(panel))
        val control = shades.control.compositeOver(panel)
        assertTrue(control.luminance() > 0f)
        assertTrue(shades.active.compositeOver(panel).luminance() > control.luminance())
        assertReadable(shades.label, control)
    }

    @Test
    fun `dark controls stay lighter than the wallpaper and the pins stay darker than the workspace`() {
        val shades = shades(dark, dark, light)
        val panel = shades.workspace.compositeOver(dark)
        val control = shades.control.compositeOver(dark)
        assertTrue(shades.pinned.compositeOver(panel).luminance() < panel.luminance())
        assertTrue(panel.luminance() > dark.luminance())
        assertTrue(control.luminance() > panel.luminance())
        assertTrue(shades.active.compositeOver(dark).luminance() > control.luminance())
    }

    @Test
    fun `a strong wallpaper leaves the pinned area and active tile distinct`() {
        for ((base, surface, text) in listOf(Triple(dark, light, dark), Triple(light, dark, light))) {
            val shades = shades(base, surface, text)
            val panel = shades.workspace.compositeOver(base)
            val pins = shades.pinned.compositeOver(panel)
            assertTrue(pins.luminance() < panel.luminance())
            assertReadable(text, pins)
            val active = shades.active.compositeOver(base)
            val control = shades.control.compositeOver(base)
            assertTrue(abs(active.luminance() - control.luminance()) > 0.01f)
        }
    }

    @Test
    fun `the hint and labels stay readable even over a very different part of a photo`() {
        val themes = listOf(light to dark, dark to Color(0xFFF0F0F0), Color.Black to Color(0xFFD1D1D1))
        val samples = listOf(Color.Black, Color.White, gray, Color(0xFF196279), Color(0xFFEDCA82))
        for ((surface, text) in themes) {
            for (base in samples) {
                val shades = shades(base, surface, text)
                for (patch in samples) {
                    val control = shades.control.compositeOver(patch)
                    assertReadable(shades.label, control)
                    assertReadable(text, control)
                    assertReadable(text, shades.active.compositeOver(patch))
                }
            }
        }
    }

    private fun shades(base: Color, surface: Color = light, text: Color = dark): HomeShades {
        val secondary = if (surface == Color.Black) Color(0xFF909090) else text.copy(alpha = 0.7f)
        return homeShades(base, surface, text, secondary)
    }

    private fun assertReadable(text: Color, background: Color) {
        val ink = text.compositeOver(background).luminance()
        val paper = background.luminance()
        val ratio = (maxOf(ink, paper) + 0.05f) / (minOf(ink, paper) + 0.05f)
        assertTrue("Contrast was $ratio for $text on $background", ratio >= 4.5f)
    }
}
