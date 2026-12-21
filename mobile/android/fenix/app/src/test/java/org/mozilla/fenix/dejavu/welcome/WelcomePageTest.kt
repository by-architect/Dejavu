/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.welcome

import org.junit.Assert.assertEquals
import org.junit.Test

class WelcomePageTest {
    @Test
    fun `setup goes from ad blocking straight to the default browser choice`() {
        assertEquals(
            listOf(
                WelcomePage.INTRO,
                WelcomePage.SEARCH,
                WelcomePage.LOOK,
                WelcomePage.BARS,
                WelcomePage.THEME,
                WelcomePage.ADS,
                WelcomePage.DEFAULT_BROWSER,
                WelcomePage.SYNC,
            ),
            WelcomePage.entries,
        )
    }
}
