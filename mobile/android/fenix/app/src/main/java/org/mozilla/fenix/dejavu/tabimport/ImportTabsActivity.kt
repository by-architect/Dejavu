/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.fenix.theme.FirefoxTheme

/** A separate share target so sharing to the browser itself still opens a page. */
class ImportTabsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val links = withContext(Dispatchers.Default) {
                BrowserLinks.fromText(intent?.sharedTabText().orEmpty())
            }
            setContent { FirefoxTheme { BrowserImportDialog(links, onDismiss = ::finish) } }
        }
    }
}
