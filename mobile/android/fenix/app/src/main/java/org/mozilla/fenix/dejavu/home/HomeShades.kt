/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

internal data class HomeShades(
    val workspace: Color,
    val pinned: Color,
    val control: Color,
    val active: Color,
    val label: Color,
)

private const val CONTROL_ALPHA = 0.72f
private const val CONTROL_TINT = 0.06f
private const val ACTIVE_TINT = 0.15f
private const val WORKSPACE_TINT = 0.07f
private const val PINNED_TINT = 0.055f
private const val MAX_PINNED_TINT = 0.22f
private const val PANEL_CONTRAST = 6.25f
private const val MIN_CONTRAST = 4.7f
private const val CONTRAST_OFFSET = 0.05f
private const val SHADE_STEP = 0.02f

/** The picture's representative colors under the same tint and opacity as the displayed wallpaper. */
internal fun wallpaperBase(colors: List<Int>, tints: List<Color>, opacity: Float, surface: Color): Color {
    if (colors.isEmpty()) return surface
    return colors.mapIndexed { index, color ->
        tints[index].copy(alpha = opacity).compositeOver(Color(color))
    }.reduceIndexed { index, average, color ->
        color.copy(alpha = 1f / (index + 1)).compositeOver(average)
    }
}

/** Leave room for darker pins and a distinct active tile even at the highest wallpaper intensity. */
internal fun homeShades(base: Color, surface: Color, text: Color, secondary: Color): HomeShades {
    val light = surface.luminance() > text.luminance()
    val worstPatch = if (light) Color.Black else Color.White
    val opposite = if (light) Color.White else Color.Black
    val candidate = worstPatch.copy(alpha = WORKSPACE_TINT).compositeOver(base)
    val highlight = worstPatch.copy(alpha = ACTIVE_TINT).compositeOver(candidate)
    val tint = if (contrast(text, highlight) >= MIN_CONTRAST) worstPatch else opposite
    val pureBlack = surface == Color.Black && base == Color.Black
    val fill = if (pureBlack) Color.Transparent else tint.copy(alpha = WORKSPACE_TINT)
    val workspace = opaqueEnough(surface.copy(alpha = 0f)) {
        contrast(text, it.compositeOver(fill).compositeOver(base)) >= PANEL_CONTRAST
    }.compositeOver(fill)
    val panel = workspace.compositeOver(base)
    val brightness = toSrgb(panel.luminance()).coerceAtLeast(PINNED_TINT)
    val pinned = Color.Black.copy(alpha = (PINNED_TINT / brightness).coerceAtMost(MAX_PINNED_TINT))

    // A small highlight or shadow under the search bar can fall outside the picture's sampled brightness range.
    fun controlShade(strength: Float, opacity: Float): Color {
        val target = tint.copy(alpha = strength).compositeOver(panel).copy(alpha = opacity)
        return opaqueEnough(target) { contrast(text, it.compositeOver(worstPatch)) >= MIN_CONTRAST }
    }

    val control = controlShade(CONTROL_TINT, CONTROL_ALPHA)
    val active = controlShade(ACTIVE_TINT, control.alpha)
    val background = control.compositeOver(worstPatch)
    fun readable(label: Color) = contrast(label, background) >= MIN_CONTRAST
    val label = opaqueEnough(secondary, ::readable).takeIf(::readable) ?: text
    return HomeShades(workspace, pinned, control, active, label)
}

private inline fun opaqueEnough(color: Color, readable: (Color) -> Boolean): Color {
    var shade = color
    while (shade.alpha < 1f && !readable(shade)) {
        shade = shade.copy(alpha = (shade.alpha + SHADE_STEP).coerceAtMost(1f))
    }
    return shade
}

private fun contrast(foreground: Color, background: Color): Float {
    val a = foreground.compositeOver(background).luminance()
    val b = background.luminance()
    return (maxOf(a, b) + CONTRAST_OFFSET) / (minOf(a, b) + CONTRAST_OFFSET)
}
