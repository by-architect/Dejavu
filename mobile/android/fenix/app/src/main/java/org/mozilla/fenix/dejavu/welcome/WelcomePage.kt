/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.welcome

/** The welcome pages, in the order they show. */
internal enum class WelcomePage {
    INTRO, IMPORT, SEARCH, LOOK, BARS, THEME, ADS, DEFAULT_BROWSER, SYNC,
    ;

    companion object {
        fun forSetup(seen: Boolean, updated: Boolean): List<WelcomePage> =
            if (!seen && !updated) entries else entries.filterNot { it == IMPORT }
    }
}
