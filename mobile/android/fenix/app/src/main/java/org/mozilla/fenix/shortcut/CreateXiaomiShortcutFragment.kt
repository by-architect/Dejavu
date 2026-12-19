/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.shortcut

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import mozilla.components.browser.state.state.TabSessionState
import org.mozilla.fenix.ext.requireComponents

/** The shortcut prompt with Xiaomi's additional instructions and shortcut creation flow. */
class CreateXiaomiShortcutFragment : CreateShortcutFragment() {
    override val showXiaomiDisclaimer = true

    override fun addShortcut(tab: TabSessionState, name: String) {
        val webApps = requireComponents.useCases.webAppUseCases
        requireActivity().lifecycleScope.launch { webApps.addToHomescreen(name) }
    }
}
