/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.lib.state.ext.observeAsComposableState
import org.mozilla.fenix.NavGraphDirections
import org.mozilla.fenix.R
import org.mozilla.fenix.components.components
import org.mozilla.fenix.dejavu.containers.ContainerPick
import org.mozilla.fenix.dejavu.containers.DejavuContainerStorage
import org.mozilla.fenix.dejavu.containers.NewTabPlaceItems
import org.mozilla.fenix.dejavu.menu.openNewTab
import org.mozilla.fenix.dejavu.settings.PageBackdrop
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.ext.components as contextComponents

/**
 * Opens a new tab from the tab bar's add tab button the way the actions bar's new tab button does: the search for it
 * shows over the page, ready to type in, see [openNewTab]. A [pick] opens it in that container, and [private] as a
 * private tab; otherwise it is private when the shown tab is.
 */
internal fun openTabBarNewTab(
    context: Context,
    navController: NavController,
    pick: ContainerPick? = null,
    private: Boolean? = null,
) {
    val tab = context.contextComponents.core.store.state.selectedTab
    if (tab == null) {
        navController.navigate(NavGraphDirections.actionGlobalHome(focusOnAddressBar = true))
        return
    }
    openNewTab(navController, tab, pick, private ?: tab.content.private)
}

/**
 * The items of the menu that holding the tab bar's add tab button opens, the same as holding the home screen's new tab
 * button: the containers to open the new tab in, or a private tab, see [NewTabPlaceItems]. Each closes the menu with
 * [dismiss] first.
 */
@Composable
internal fun TabBarNewTabMenu(navController: NavController, dismiss: () -> Unit) {
    val context = LocalContext.current
    val records by remember { DejavuContainerStorage.get(context).records }.collectAsState()
    val workspaces by remember { WorkspaceRepository.get(context).state }.collectAsState()
    val selectedTabId by components.core.store.observeAsComposableState { it.selectedTabId }
    val isDevice = selectedTabId?.let { workspaces.isDeviceWorkspace(workspaces.workspaceOf(it)) } == true
    NewTabPlaceItems(
        containers = records.orEmpty(),
        showContainers = !isDevice,
        onPick = { pick ->
            dismiss()
            openTabBarNewTab(context, navController, pick = pick)
        },
        onNewPrivateTab = {
            dismiss()
            openTabBarNewTab(context, navController, private = true)
        },
        onManageContainers = {
            dismiss()
            val open = { navController.navigate(R.id.dejavu_containers_graph) }
            selectedTabId?.let { PageBackdrop.openOverPage(it, open) } ?: open()
        },
    )
}
