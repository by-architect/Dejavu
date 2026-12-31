/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.YearMonth
import mozilla.components.compose.base.theme.Theme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.theme.FirefoxTheme
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS-w360dp-h800dp")
class CoffeePageTest {
    @get:Rule val compose = createComposeRule()

    private fun show(names: List<String>) {
        val history =
            mapOf(
                YearMonth.of(2026, 12) to listOf("Ada") + List(24) { "Supporter $it" },
                YearMonth.of(2025, 12) to listOf("Earlier supporter"),
            )
        val data = CoffeeMonth(YearMonth.of(2027, 1), 0, names, history)
        compose.setContent {
            FirefoxTheme(theme = Theme.Oled) { CoffeePage(data, retry = {}, donate = {}) }
        }
    }

    @Test
    fun `current names come first and older months scroll even with repeat supporters`() {
        show(listOf("Current supporter", "Ada"))
        compose.onNodeWithText("Current supporter").assertIsDisplayed()
        compose.onNodeWithText("December 2026").assertIsDisplayed()
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("December 2025"))
        list.performScrollToNode(hasText("Earlier supporter"))
        compose.onNodeWithText("Earlier supporter").assertIsDisplayed()
        list.performScrollToNode(hasText("Current supporter"))
    }

    @Test
    fun `an empty January still shows December`() {
        show(emptyList())
        compose.onNodeWithText("No public supporters yet this month.").assertIsDisplayed()
        compose.onNodeWithText("December 2026").assertIsDisplayed()
        compose.onNodeWithText("Ada").assertIsDisplayed()
    }
}
