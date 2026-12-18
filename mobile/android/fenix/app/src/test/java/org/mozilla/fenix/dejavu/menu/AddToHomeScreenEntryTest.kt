/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.menu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddToHomeScreenEntryTest {
    @Test
    fun `Add to Home screen can be added to the menu and bars without changing their defaults`() {
        val entry = MoreMenuEntry.BuiltIn(MoreMenuItem.ADD_TO_HOME_SCREEN)

        assertTrue(entry in MoreMenuLayout.available(emptyList()))
        assertTrue(entry in ActionsBarLayout.available(emptyList()))
        assertEquals(entry, MoreMenuLayout.entryOf("add_to_home_screen", emptyList()))
        assertEquals(entry, ActionsBarLayout.entryOf("add_to_home_screen", emptyList()))
        assertFalse(entry.key in MoreMenuLayout.DEFAULT.flatten())
        assertFalse(entry.key in ActionsBarLayout.DEFAULT)
    }

    @Test
    fun `only a normal web page on a launcher that supports shortcuts can be added`() {
        val page = MoreMenuState(isWebPage = true)

        assertTrue(page.canAddToHomeScreen(pinningSupported = true))
        assertFalse(page.canAddToHomeScreen(pinningSupported = false))
        assertFalse(page.copy(isPrivate = true).canAddToHomeScreen(pinningSupported = true))
        assertFalse(page.copy(isWebPage = false).canAddToHomeScreen(pinningSupported = true))
    }
}
