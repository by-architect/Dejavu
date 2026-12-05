/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package mozilla.components.lib.installation.blockstore

import android.content.Context
import java.util.Date

/**
 * The install state of the app on this device.
 *
 * @property installCount Number of times the app has been installed, including the current install.
 * @property previousLastSeenDate Date the app was last opened before the current install, or null if there is no
 *   previous install.
 */
data class InstallState(
    val installCount: Int,
    val previousLastSeenDate: Date?,
)

/**
 * Stores the install count and the last date the app was opened.
 *
 * Kept so that everything calling into this module still compiles; this build has no Block Store, so it records
 * nothing and never reports an install.
 */
interface InstallBlockStore {
    /**
     * Records that the app was opened.
     *
     * @return Always null, as when Block Store is unavailable.
     */
    suspend fun recordAppOpen(): Result<InstallState?>

    companion object {

        /**
         * Creates a [InstallBlockStore] that records nothing.
         *
         * @param context Unused; kept for the same API.
         */
        @Suppress("UNUSED_PARAMETER")
        fun create(context: Context): InstallBlockStore =
            object : InstallBlockStore {
                override suspend fun recordAppOpen(): Result<InstallState?> = Result.success(null)
            }
    }
}
