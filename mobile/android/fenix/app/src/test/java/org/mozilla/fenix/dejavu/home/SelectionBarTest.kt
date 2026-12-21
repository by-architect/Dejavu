/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.actions.RowAction
import org.mozilla.fenix.dejavu.actions.TabAction
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.settings.resolveSelectionActions

@RunWith(AndroidJUnit4::class)
class SelectionBarTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `Edit follows a full row of actions and keeps the same button width`() {
        val actions =
            listOf(
                    TabAction.PIN,
                    TabAction.SLEEP,
                    TabAction.SHARE,
                    TabAction.WHATSAPP,
                    TabAction.COPY_LINK,
                    TabAction.CLOSE,
                )
                .map { RowAction.BuiltIn(it) }
        compose.setContent { SelectionBar(actions, onAction = {}) }

        fun bounds(label: Int) = compose.onNodeWithText(testContext.getString(label)).fetchSemanticsNode().boundsInRoot
        val close = bounds(R.string.dejavu_action_close)
        val edit = bounds(R.string.dejavu_menu_edit)
        assertTrue(edit.top >= close.bottom)
        assertEquals(close.width, edit.width, 1f)
    }

    @Test
    fun `Edit can hide and bring back the last action without running a tab action`() {
        val settings = DejavuSettings.get(testContext)
        val edit = testContext.getString(R.string.dejavu_menu_edit)
        val done = testContext.getString(R.string.dejavu_done)
        val whatsApp = testContext.getString(R.string.dejavu_action_whatsapp)
        val checkbox = hasText(whatsApp) and isToggleable()
        val clicked = mutableListOf<String>()
        compose.setContent {
            val hidden by settings.hiddenSelectionKeys.collectAsState()
            val actions = resolveSelectionActions(hidden, emptyList()).filter { it.key == TabAction.WHATSAPP.key }
            SelectionBar(actions, onAction = { clicked += it.key })
        }

        compose.onNodeWithText(edit).performClick()
        compose.onNode(checkbox).performScrollTo().assertIsOn().performClick()
        compose.onNodeWithText(done).performClick()
        compose.onNodeWithText(whatsApp).assertDoesNotExist()

        compose.onNodeWithText(edit).assertIsDisplayed().performClick()
        compose.onNode(checkbox).performScrollTo().assertIsOff().performClick()
        compose.onNodeWithText(done).performClick()
        compose.onNodeWithText(whatsApp).performClick()
        assertEquals(listOf(TabAction.WHATSAPP.key), clicked)
    }
}
