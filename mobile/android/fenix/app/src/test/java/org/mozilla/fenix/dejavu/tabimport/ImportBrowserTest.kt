/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ImportBrowserTest {
    @Test
    fun `browsers reported more than once appear once and this installation is excluded`() {
        val browsers = listOf(
            activity("com.android.chrome"),
            activity("org.mozilla.firefox"),
            activity("com.android.chrome"),
            activity("com.brave.browser"),
            activity("another.browser"),
        )

        assertEquals(
            listOf("com.android.chrome", "com.brave.browser", "another.browser"),
            browserApps(browsers, "org.mozilla.firefox").map { it.packageName },
        )
    }

    @Test
    fun `disabled suspended and private browser activities are not offered`() {
        val browsers = listOf(
            activity("private").apply { exported = false },
            activity("disabled").apply { enabled = false },
            activity("disabled.app").apply { applicationInfo.enabled = false },
            activity("suspended").apply { applicationInfo.flags = ApplicationInfo.FLAG_SUSPENDED },
        )

        assertTrue(browserApps(browsers, "my.browser").isEmpty())
    }

    private fun activity(app: String) = ActivityInfo().apply {
        exported = true
        applicationInfo = ApplicationInfo().apply { packageName = app }
    }
}
