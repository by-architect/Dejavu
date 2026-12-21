/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressBarDomainTest {
    @Test
    fun `only a title that is the domain itself takes the place of the domain line`() {
        assertTrue(isSameDomain("example.com", "example.com"))
        assertTrue(isSameDomain(" WWW.Example.com ", "example.com"))
        assertTrue(isSameDomain("long-name.badssl.com", "long-name.badssl.com"))
    }

    @Test
    fun `a title that only mentions a domain never hides the real one`() {
        assertFalse(isSameDomain("accounts.google.com - Sign in - localhost", "localhost"))
        assertFalse(isSameDomain("example.com/page", "example.com"))
        assertFalse(isSameDomain("Example Domain", "example.com"))
    }
}
