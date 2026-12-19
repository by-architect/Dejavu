/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.welcome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WelcomePageTest {
    @Test
    fun `only an unfinished first setup offers the browser import step`() {
        val first = WelcomePage.forSetup(seen = false, updated = false)
        assertEquals(WelcomePage.INTRO, first.first())
        assertEquals(WelcomePage.IMPORT, first[first.indexOf(WelcomePage.ADS) + 1])
        assertEquals(WelcomePage.SYNC, first.last())
        assertFalse(WelcomePage.IMPORT in WelcomePage.forSetup(seen = true, updated = false))
        assertFalse(WelcomePage.IMPORT in WelcomePage.forSetup(seen = false, updated = true))
        assertFalse(WelcomePage.IMPORT in WelcomePage.forSetup(seen = true, updated = true))
    }
}
