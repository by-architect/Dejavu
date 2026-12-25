/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.content.Context
import android.content.pm.ActivityInfo
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.SessionState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.compose.browser.toolbar.store.BrowserToolbarAction
import mozilla.components.compose.browser.toolbar.store.BrowserToolbarInteraction.BrowserToolbarEvent
import mozilla.components.compose.browser.toolbar.store.BrowserToolbarState
import mozilla.components.concept.engine.utils.ABOUT_HOME_URL
import mozilla.components.lib.state.Store
import org.mozilla.fenix.NavGraphDirections
import org.mozilla.fenix.R
import org.mozilla.fenix.components.Components
import org.mozilla.fenix.components.menu.MenuAccessPoint
import org.mozilla.fenix.components.toolbar.PageOriginInteractions
import org.mozilla.fenix.components.toolbar.gestures.ToolbarVerticalGesturesHandler
import org.mozilla.fenix.dejavu.containers.ContainerPick
import org.mozilla.fenix.dejavu.containers.DejavuContainerStorage
import org.mozilla.fenix.dejavu.containers.TemporaryContainers
import org.mozilla.fenix.dejavu.containers.reopenInContainer
import org.mozilla.fenix.dejavu.home.displayTitle
import org.mozilla.fenix.dejavu.home.titleOf
import org.mozilla.fenix.dejavu.menu.DejavuMenu
import org.mozilla.fenix.dejavu.menu.MoreMenuSwipe
import org.mozilla.fenix.dejavu.menu.runActionsBarEntry
import org.mozilla.fenix.dejavu.ui.hasBlackSurface
import org.mozilla.fenix.dejavu.workspaces.SplitOrientation
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.ext.requireComponents

/**
 * Dejavu's changes to the browser toolbar: one row with the address bar and the buttons beside it, above pages or
 * below them, and the actions bar below pages unless the address bar is the only bar, see [BarsLayout]. The menu opens
 * by swiping the actions bar, or the address bar where it is the only one, so it has no menu button, and tabs are
 * managed from the home screen, so it has no tab counter.
 */
object DejavuToolbar {
    const val enabled: Boolean = true

    val showTabCounter: Boolean = false

    internal fun barColor(scheme: ColorScheme): Color =
        if (scheme.hasBlackSurface) scheme.surface else scheme.surface.copy(alpha = GLASS_BAR_ALPHA)

    /** The page shows through the bars except on a pure black background. */
    fun glass(scheme: ColorScheme): ColorScheme =
        scheme.copy(
            surface = barColor(scheme),
            surfaceContainerHigh = if (scheme.hasBlackSurface) scheme.surface else scheme.surfaceContainerHigh,
            surfaceContainerHighest = scheme.onSurface.copy(alpha = GLASS_FIELD_ALPHA),
        )

    private const val GLASS_BAR_ALPHA = 0.84f
    private const val GLASS_FIELD_ALPHA = 0.09f

    /**
     * What the address bar shows until it is focused: the tab's title as the home screen shows it, or the address
     * when the page has no title.
     */
    fun displayText(tab: TabSessionState?): String {
        tab ?: return ""
        return WorkspaceRepository.peek()?.state?.value?.titleOf(tab) ?: tab.displayTitle
    }

    /** The user tapped the site's shield at the start of the address bar, see [ShieldButton]. */
    data object ShieldRequested : DejavuToolbarEvent

    /** The user tapped the entry with [key] of the actions bar. */
    data class MenuEntryClicked(val key: String) : DejavuToolbarEvent

    /** The user tapped the search button of the actions bar. */
    data object SearchClicked : DejavuToolbarEvent

    /** The user asked for the whole "More" menu without swiping the bar that opens it, from a screen reader. */
    data object MenuRequested : DejavuToolbarEvent

    /** The user asked for the page's details, from a screen reader. */
    data object PageInfoRequested : DejavuToolbarEvent

    /** Carries out [event], with [navController] and the [store] of the address bar. */
    fun onEvent(
        context: Context,
        navController: NavController,
        store: Store<BrowserToolbarState, BrowserToolbarAction>,
        event: DejavuToolbarEvent,
    ) {
        when (event) {
            ShieldRequested -> navController.openDejavuShield()
            is MenuEntryClicked -> runActionsBarEntry(context, navController, event.key)
            SearchClicked -> store.dispatch(PageOriginInteractions.OriginClicked)
            MenuRequested -> navController.openDejavuMenu(fromBar = true)
            PageInfoRequested -> navController.openDejavuPageInfo()
        }
    }

    /**
     * Reopens the tab with [tabId] in the container [pick] stands for, keeping its place, pin and workspace, as the
     * menu of the page counter does (#327). Nothing changes for a tab already in it.
     */
    fun moveTabToContainer(context: Context, tabId: String, pick: ContainerPick) {
        val components = context.components
        val store = components.core.store
        val tab = store.state.findTab(tabId) ?: return
        if (tab.content.private) return
        val contextId = when (pick) {
            ContainerPick.NoContainer -> null
            ContainerPick.Temporary -> TemporaryContainers.create(store, DejavuContainerStorage.get(context))
            is ContainerPick.Container -> pick.contextId
        }
        if (contextId == tab.contextId) return
        val repository = WorkspaceRepository.peek()
        repository?.state?.value?.pinOf(tab.id)?.let { repository.setPinContainer(setOf(it.id), contextId) }
        components.reopenInContainer(
            tab,
            contextId,
            repository,
            selected = store.state.selectedTabId == tab.id,
            load = true,
        )
    }
}

/**
 * Handles Back on a tab with no earlier page: closes the tab, then shows the tab it was opened from, or the home screen
 * when that one is gone too. A tab opened on the homepage counts as having no earlier page, as Back would show the
 * home screen with the tab left open. A pinned tab keeps its pin. Custom tabs and tabs opened by other apps keep
 * Fenix's behavior. Called before the tab goes back in its history. A tab of a locked workspace, which the browser
 * covers, is left as it is for the workspaces.
 *
 * @return Whether Back was handled.
 */
fun Fragment.handleDejavuBackPressed(customTabSessionId: String?): Boolean {
    if (customTabSessionId != null) return false
    if (showsLockedTab()) {
        findNavController().navigate(NavGraphDirections.actionGlobalHome())
        return true
    }
    val tab = requireComponents.core.store.state.selectedTab ?: return false
    if (tab.source is SessionState.Source.External || tab.canGoBackToPage) return false

    closeShownTab(requireComponents, findNavController(), tab)
    return true
}

/** The tab with [tabId], or the shown tab when [tabId] is `null`. */
internal fun BrowserState.tabOrShown(tabId: String?): TabSessionState? =
    if (tabId == null) selectedTab else findTab(tabId)

/** Whether Back would show an earlier page of this tab, rather than the homepage it was opened on. */
internal val TabSessionState.canGoBackToPage: Boolean
    get() {
        val earlier = content.history.items.take(content.history.currentIndex)
        return if (earlier.isEmpty()) content.canGoBack else earlier.any { it.uri != ABOUT_HOME_URL }
    }

/**
 * Gives the screen its usual rotation back when a page leaves fullscreen while this browser screen is stopped, as when
 * the app goes to the background during a sideways video. The features that turn the screen back stop with the browser
 * screen and miss it, so the app could stay sideways (issue #185).
 */
fun Fragment.restoreDejavuRotationAfterFullscreen() {
    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}

/** Closes [tab], the shown one, then shows the tab it was opened from, or the home screen when that one is gone too. */
internal fun closeShownTab(components: Components, navController: NavController, tab: TabSessionState) {
    if (tab.parentId?.let { components.core.store.state.findTab(it) } != null) {
        components.useCases.tabsUseCases.removeTab(tab.id, selectParentIfExists = true)
    } else {
        // The page shrinks back into the tab's row on the home screen before the tab closes, so it does not switch to
        // another tab first either.
        TabZoom.zoomOut(
            tabId = tab.id,
            leave = { navController.navigate(NavGraphDirections.actionGlobalHome()) },
            afterLeaving = { components.useCases.tabsUseCases.removeTab(tab.id) },
        )
    }
}

/** An interaction with Dejavu's parts of the browser toolbars, carried out by [DejavuToolbar.onEvent]. */
sealed interface DejavuToolbarEvent : BrowserToolbarEvent

/**
 * Opens the "More" menu of the browser, as swiping the bar that opens it does.
 *
 * @param fromBar Whether the menu grows out of the bar that opens it, as when swiping that bar, rather than coming
 *   down from the top of the screen.
 * @param opening What the menu shows first.
 * @param splitWay How a tab picked for a split view shows next to the shown one.
 * @param anchored Whether the menu is the compact panel under the docked sidebar's button.
 */
fun NavController.openDejavuMenu(
    fromBar: Boolean,
    opening: DejavuMenu.Opening = DejavuMenu.Opening.MENU,
    splitWay: SplitOrientation? = null,
    anchored: Boolean = false,
) {
    val directions = NavGraphDirections.actionGlobalDejavuMenu(accessPoint = MenuAccessPoint.Browser)
    if (currentDestination?.id != R.id.browserFragment) return
    val arguments = DejavuMenu.arguments(fromBar, opening, splitWay, anchored)
    navigate(directions.actionId, directions.arguments.apply { putAll(arguments) })
}

/** Opens the details of the shown page, which grow out of the address bar. */
fun NavController.openDejavuPageInfo() = openDejavuMenu(fromBar = true, opening = DejavuMenu.Opening.PAGE_INFO)

/** Opens the site's shield, which grows out of the address bar, see [ShieldButton]. */
fun NavController.openDejavuShield() = openDejavuMenu(fromBar = true, opening = DejavuMenu.Opening.SHIELD)

/**
 * Opens the site's shield in place of another panel of the menu's dialog, like the page's details: the dialog goes and
 * comes back with the shield. Does nothing once the browser is gone from behind the dialog.
 */
fun NavController.switchToDejavuShield() {
    if (currentDestination?.id != R.id.menuFragment && currentDestination?.id != R.id.browserFragment) return
    val directions = NavGraphDirections.actionGlobalDejavuMenu(accessPoint = MenuAccessPoint.Browser)
    val arguments = DejavuMenu.arguments(fromBar = true, opening = DejavuMenu.Opening.SHIELD)
    navigate(
        directions.actionId,
        directions.arguments.apply { putAll(arguments) },
        NavOptions.Builder().setPopUpTo(R.id.browserFragment, false).build(),
    )
}

/**
 * Opens the "More" menu with a swipe on the bar that opens it, the menu following the finger until it lets go: when
 * [down], a swipe down on the address bar at the top, else a swipe up on the bar at the bottom. It only takes the swipe
 * where the layout of the bars opens the menu that way.
 */
internal fun NavController.moreMenuSwipe(down: Boolean) = object : ToolbarVerticalGesturesHandler.MenuSwipe {
    override fun onStart(): Boolean {
        if (currentDestination?.id != R.id.browserFragment || context.barsLayout.menuFromTop != down) return false
        MoreMenuSwipe.start()
        openDejavuMenu(fromBar = true)
        return true
    }

    override fun onMove(distance: Float) = MoreMenuSwipe.move(distance)

    override fun onEnd(velocity: Float) = MoreMenuSwipe.end(velocity)
}
