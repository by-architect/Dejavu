/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R

@RunWith(AndroidJUnit4::class)
class SliderRowTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `slider labels follow the wallpaper theme when it differs from the surrounding text color`() {
        val intensity = R.string.dejavu_workspace_theme_intensity
        val grain = R.string.dejavu_workspace_theme_grain
        val dark = darkColorScheme()
        val light = lightColorScheme()
        compose.setContent {
            Column {
                MaterialTheme(colorScheme = dark) {
                    CompositionLocalProvider(LocalContentColor provides Color.Black) {
                        SliderRow(intensity, 0.5f, 0f..1f) {}
                    }
                }
                MaterialTheme(colorScheme = light) {
                    CompositionLocalProvider(LocalContentColor provides Color.White) {
                        SliderRow(grain, 0.5f, 0f..1f) {}
                    }
                }
            }
        }

        assertEquals(dark.onSurface, labelColor(intensity))
        assertEquals(light.onSurface, labelColor(grain))
    }

    private fun labelColor(label: Int): Color {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(testContext.getString(label))
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single().layoutInput.style.color
    }
}
