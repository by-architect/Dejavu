/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.every
import mozilla.components.compose.base.theme.Theme
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.helpers.perf.TestStrictModeManager
import org.mozilla.fenix.theme.FirefoxTheme
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AmoledMenuTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-xxhdpi")
    fun `a narrow phone shows a black surface and an explicit on or off label`() {
        every { testContext.components.strictMode } returns TestStrictModeManager()
        val enabled = mutableStateOf<Boolean?>(true)
        val theme = mutableStateOf(Theme.Oled)
        compose.setContent {
            FirefoxTheme(theme = theme.value) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                    MoreMenu(
                        rows = MoreMenuLayout.resolve(MoreMenuLayout.DEFAULT, emptyList()),
                        state = MoreMenuState(isWebPage = true, amoledEnabled = enabled.value),
                        extensions = emptyList(),
                        extensionsExpanded = false,
                        onToggleExtensions = {},
                        onEntryClick = { enabled.value = enabled.value != true },
                        onManageExtensions = {},
                    )
                }
            }
        }
        compose.onNodeWithText("AMOLED on").assertIsDisplayed()
        assertEquals(Color.Black, backgroundPixel())
        compose.onNodeWithText("AMOLED on").performClick()
        compose.onNodeWithText("AMOLED off").assertIsDisplayed().performClick()
        compose.onNodeWithText("AMOLED on").assertIsDisplayed()
        compose.runOnIdle {
            enabled.value = null
            theme.value = Theme.Dark
        }
        compose.onNodeWithText("AMOLED pages").assertIsNotEnabled()
        assertEquals(Color(0xFF1B1B1B), backgroundPixel())
        compose.runOnIdle { theme.value = Theme.Light }
        assertEquals(Color(0xFFF6F6F6), backgroundPixel())
    }

    private fun backgroundPixel(): Color {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        return pixels[pixels.width / 2, pixels.height - 1]
    }
}
