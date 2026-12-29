/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.menu

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.utils.Settings
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS")
class PageZoomRowTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `the compact menu can zoom out, reset, and zoom in without closing`() {
        val tab = createTab("https://example.org")
        val store = BrowserStore(initialState = BrowserState(tabs = listOf(tab), selectedTabId = tab.id))
        val zoom = Settings(testContext).pageZoom
        compose.setContent { Box(Modifier.width(256.dp)) { PageZoomRow(zoom, tab, store) } }

        fun button(label: String) = compose.onNodeWithContentDescription(label).assertIsDisplayed()
        button("Page zoom − 85%").performClick()
        assertEquals(85, zoom.percent(tab))
        button("85%, Reset").performClick()
        assertEquals(100, zoom.percent(tab))
        for (step in listOf(115, 130, 145, 160, 175, 190, 200)) {
            button("Page zoom + $step%").performClick()
        }
        button("Page zoom +").assertIsNotEnabled()
        assertEquals(200, zoom.percent(tab))
        button("200%, Reset").performClick()
        assertEquals(100, zoom.percent(tab))
    }
}
