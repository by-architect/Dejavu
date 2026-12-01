/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package mozilla.components.browser.state.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * Dejavu: the new tabs whose page the app loads into them later, like the page of a file it reads first. Linking the
 * engine session of such a tab loads nothing, so that page is its only load: a first load of the tab's address could
 * otherwise reach the engine after it and replace it.
 */
object DeferredInitialLoads {
    private val tabIds = ConcurrentHashMap.newKeySet<String>()

    /** Makes linking the first engine session of the tab [tabId] load nothing. Call it right after adding the tab. */
    fun add(tabId: String) {
        tabIds.add(tabId)
    }

    /** Lets the tab [tabId] load its address again when its engine session is linked. */
    fun remove(tabId: String) {
        tabIds.remove(tabId)
    }

    /** Whether linking the engine session of the tab [tabId] loads nothing, once. */
    internal fun consume(tabId: String): Boolean = tabIds.remove(tabId)
}
