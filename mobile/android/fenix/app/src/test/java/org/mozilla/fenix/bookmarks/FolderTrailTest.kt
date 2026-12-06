/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.bookmarks

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTrailTest {
    @Test
    fun `opening folders goes forward`() {
        val trail = FolderTrail()

        assertFalse(trail.show("root"))
        assertFalse(trail.show("work"))
        assertFalse(trail.show("work/tools"))
    }

    @Test
    fun `going up to a folder shown before goes back`() {
        val trail = FolderTrail()
        trail.show("root")
        trail.show("work")
        trail.show("work/tools")

        assertTrue(trail.show("work"))
        assertTrue(trail.show("root"))
    }

    @Test
    fun `a folder opened after going back up goes forward again`() {
        val trail = FolderTrail()
        trail.show("root")
        trail.show("work")
        trail.show("root")

        assertFalse(trail.show("work"))
        assertFalse(trail.show("home"))
    }

    @Test
    fun `showing the same folder again counts as going back`() {
        val trail = FolderTrail()
        trail.show("root")

        assertTrue(trail.show("root"))
    }
}
