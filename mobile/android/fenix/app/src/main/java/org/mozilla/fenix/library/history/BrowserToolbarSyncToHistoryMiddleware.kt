/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.library.history

import mozilla.components.compose.browser.toolbar.concept.Action.ActionButtonRes
import mozilla.components.compose.browser.toolbar.store.BrowserEditToolbarAction.SearchActionsStartUpdated
import mozilla.components.compose.browser.toolbar.store.BrowserToolbarAction
import mozilla.components.compose.browser.toolbar.store.BrowserToolbarAction.ExitEditMode
import mozilla.components.compose.browser.toolbar.store.BrowserToolbarInteraction.BrowserToolbarEvent
import mozilla.components.compose.browser.toolbar.store.BrowserToolbarState
import mozilla.components.compose.browser.toolbar.store.BrowserToolbarStore
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.library.history.HistoryFragmentAction.SearchDismissed

/**
 * [BrowserToolbarStore] middleware that will synchronize history searches being ended when the toolbar exits search
 * mode.
 */
class BrowserToolbarSyncToHistoryMiddleware(private val historyStore: HistoryFragmentStore) :
    Middleware<BrowserToolbarState, BrowserToolbarAction> {
    override fun invoke(
        store: Store<BrowserToolbarState, BrowserToolbarAction>,
        next: (BrowserToolbarAction) -> Unit,
        action: BrowserToolbarAction,
    ) {
        // Dejavu: the field starts with a back button that ends the search, as the other pages' searches do.
        if (action is SearchActionsStartUpdated && action.actions.isEmpty()) {
            next(SearchActionsStartUpdated(listOf(HistorySearchBack.button)))
            return
        }

        next(action)

        if ((action is ExitEditMode || action is HistorySearchBack) && historyStore.state.isSearching) {
            historyStore.dispatch(SearchDismissed)
        }
    }
}

/** Dejavu: the back button at the start of the history search's field, which ends the search. */
internal data object HistorySearchBack : BrowserToolbarEvent {
    val button =
        ActionButtonRes(
            drawableResId = iconsR.drawable.mozac_ic_back_24,
            contentDescription = R.string.bookmark_close_search_description,
            onClick = this,
        )
}
