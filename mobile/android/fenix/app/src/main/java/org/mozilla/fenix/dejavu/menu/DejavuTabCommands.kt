/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.menu

import android.content.Context
import android.widget.Toast
import androidx.navigation.NavController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.state.recover.TabState
import org.mozilla.fenix.NavGraphDirections
import org.mozilla.fenix.R
import org.mozilla.fenix.components.Components
import org.mozilla.fenix.components.appstate.AppAction.ReaderViewAction.ReaderViewDismissed
import org.mozilla.fenix.components.appstate.AppAction.ReaderViewAction.ReaderViewStarted
import org.mozilla.fenix.dejavu.NewTabContainerChoice
import org.mozilla.fenix.dejavu.actions.ActionContext
import org.mozilla.fenix.dejavu.actions.CustomAction
import org.mozilla.fenix.dejavu.actions.CustomActionRunner
import org.mozilla.fenix.dejavu.actions.ShareActionRunner
import org.mozilla.fenix.dejavu.browser.NewTabSearch
import org.mozilla.fenix.dejavu.browser.SavePage
import org.mozilla.fenix.dejavu.browser.SearchBackdrop
import org.mozilla.fenix.dejavu.containers.ContainerPick
import org.mozilla.fenix.dejavu.containers.DejavuContainerStorage
import org.mozilla.fenix.dejavu.discover.newThing
import org.mozilla.fenix.dejavu.home.ClosedTabReopener
import org.mozilla.fenix.dejavu.home.folderPathOf
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.workspaces.MAX_ESSENTIALS
import org.mozilla.fenix.dejavu.workspaces.PinSource
import org.mozilla.fenix.dejavu.workspaces.SplitOrientation
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.dejavu.workspaces.WorkspaceState

/** The entries of the "More" menu that only Dejavu has, carried out on [tab]. */
internal class DejavuTabCommands(
    private val context: Context,
    private val components: Components,
    private val repository: WorkspaceRepository,
    private val settings: DejavuSettings,
    private val tab: TabSessionState,
) {
    private val appContext = context.applicationContext
    private val sessionUseCases = components.useCases.sessionUseCases

    /**
     * Carries out [item] if it is one of Dejavu's own entries.
     *
     * @return Whether [item] was carried out.
     */
    fun run(item: MoreMenuItem, workspaces: WorkspaceState): Boolean {
        item.newThing?.let { settings.markNewThingSeen(it.key) }
        val pin = workspaces.pinOf(tab.id)
        when (item) {
            MoreMenuItem.AMOLED_PAGES -> components.core.amoledPages.toggle(tab)
            MoreMenuItem.SAVE_PAGE -> SavePage.save(appContext, tab)
            MoreMenuItem.SAVE_AS_PDF -> sessionUseCases.saveToPdf(tab.id)
            MoreMenuItem.SCREENSHOT -> FullPageScreenshot.take(context, components, tab)
            MoreMenuItem.PRINT -> sessionUseCases.printContent(tab.id)
            MoreMenuItem.PIN_TAB ->
                if (pin != null && !pin.essential) repository.unpin(setOf(pin.id)) else repository.pinTabs(listOf(tab.toPinSource()))
            MoreMenuItem.ESSENTIAL_TAB -> toggleEssential(workspaces)
            MoreMenuItem.RESET_PINNED_URL -> pin?.url?.let { sessionUseCases.loadUrl(it, tab.id) }
            MoreMenuItem.REPLACE_PINNED_URL -> pin?.let { repository.replacePinUrl(it.id, tab.content.url, tab.content.title) }
            MoreMenuItem.SPLIT_VIEW -> repository.unsplit(setOf(tab.id))
            MoreMenuItem.READER_VIEW ->
                components.appStore.dispatch(if (tab.readerState.active) ReaderViewDismissed else ReaderViewStarted)
            MoreMenuItem.RESTORE_CLOSED_TAB ->
                restoreClosedTab(appContext, components, repository, private = tab.content.private)
            MoreMenuItem.FULL_SCREEN -> settings.setFullScreenView(!settings.fullScreenView.value)
            else -> return false
        }
        return true
    }

    /**
     * Shows [tab] and [other] together, the way [way] has them, and next to each other in the tab list when neither is
     * pinned.
     */
    fun split(workspaces: WorkspaceState, other: TabSessionState, way: SplitOrientation) {
        repository.createSplit(tab.id, other.id, way)
        if (workspaces.pinOf(tab.id) == null && workspaces.pinOf(other.id) == null) {
            components.core.store.dispatch(TabListAction.MoveTabsAction(listOf(other.id), tab.id, placeAfter = true))
        }
    }

    fun runCustomAction(action: CustomAction, workspaces: WorkspaceState) {
        if (tab.content.private) return
        if (action.share != null) {
            ShareActionRunner.run(appContext, action, listOf(tab.content.url to tab.content.title))?.let { message ->
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            }
            return
        }
        val pin = workspaces.pinOf(tab.id)
        val workspaceId = pin?.workspaceId ?: workspaces.workspaceOf(tab.id)
        val container = tab.contextId?.let { id ->
            DejavuContainerStorage.get(appContext).records.value?.firstOrNull { it.contextId == id }?.name
        }
        val actionContext = ActionContext(
            url = tab.content.url,
            title = tab.content.title,
            container = container.orEmpty(),
            workspace = workspaces.workspaces.firstOrNull { it.id == workspaceId }?.name.orEmpty(),
            folderPath = pin?.let { workspaces.folderPathOf(it) }.orEmpty(),
            date = SimpleDateFormat(ISO_DATE_PATTERN, Locale.US).format(Date()),
        )
        components.applicationScope.launch(Dispatchers.Main) {
            val result = CustomActionRunner(components.core.client).run(action, listOf(actionContext))
            Toast.makeText(appContext, result.message(appContext, action, 1), Toast.LENGTH_LONG).show()
        }
    }

    private fun toggleEssential(workspaces: WorkspaceState) {
        val pin = workspaces.pinOf(tab.id)
        if (pin?.essential == true) {
            repository.removeFromEssentials(setOf(pin.id), workspaces.workspaceOf(tab.id))
            return
        }
        val before = repository.state.value.essentials.size
        repository.addToEssentials(
            sources = if (pin == null) listOf(tab.toPinSource()) else emptyList(),
            pinIds = setOfNotNull(pin?.id),
            perContainer = settings.essentialsPerContainer.value,
        )
        if (repository.state.value.essentials.size == before) {
            Toast.makeText(appContext, appContext.getString(R.string.dejavu_essentials_full, MAX_ESSENTIALS), Toast.LENGTH_SHORT)
                .show()
        }
    }

    private fun TabSessionState.toPinSource() = PinSource(id, content.url, content.title, contextId)

    private companion object {
        const val ISO_DATE_PATTERN = "yyyy-MM-dd'T'HH:mm:ssXXX"
    }
}

/**
 * Opens the home screen with the address bar ready for a new tab, which is private when [tab], the shown tab, is:
 * what the user enters there opens in the new tab. A [pick] opens it in that container instead, and [private] as a
 * private tab, as the tab bar's new tab button offers when held.
 */
internal fun openNewTab(
    navController: NavController,
    tab: TabSessionState,
    pick: ContainerPick? = null,
    private: Boolean = tab.content.private,
) {
    when {
        pick != null -> NewTabContainerChoice.set(pick)
        private -> NewTabContainerChoice.setPrivate()
        else -> NewTabContainerChoice.clear()
    }
    if (navController.currentDestination?.id != R.id.browserFragment) {
        NewTabSearch.clear()
        navController.navigate(NavGraphDirections.actionGlobalHome(focusOnAddressBar = true))
        return
    }
    NewTabSearch.start(tab.id)
    SearchBackdrop.capturePage(tab.id) {
        navController.navigate(
            NavGraphDirections.actionGlobalHome(focusOnAddressBar = true, sessionToStartSearchFor = tab.id),
        )
    }
}

/** Shared by every menu, so that it knows the closed tabs it is already bringing back. */
private var reopener: ClosedTabReopener? = null

/**
 * Brings back the tab closed last in [private] or normal browsing. A normal one comes back in the workspace it was
 * closed in, as the home's button does, see [ClosedTabReopener]. A private one only while undo still offers it, as
 * private tabs are never kept among the recently closed ones. Used by the menu and the actions bar.
 */
internal fun restoreClosedTab(
    context: Context,
    components: Components,
    repository: WorkspaceRepository,
    private: Boolean,
) {
    val state = components.core.store.state
    val choice = restoreChoiceOf(
        private = private,
        undoTabs = state.undoHistory.tabs.map { it.state },
        closedTabs = state.closedTabs,
    )
    when (choice) {
        RestoreChoice.Undo -> components.useCases.tabsUseCases.undo()
        RestoreChoice.Reopen -> {
            val shared = reopener
                ?: ClosedTabReopener(context.applicationContext, components, repository, components.applicationScope)
                    .also { reopener = it }
            if (shared.reopen() == null) showNoClosedTabs(context)
        }
        RestoreChoice.None -> showNoClosedTabs(context)
    }
}

private fun showNoClosedTabs(context: Context) =
    Toast.makeText(context.applicationContext, R.string.dejavu_no_closed_tabs, Toast.LENGTH_SHORT).show()

/** What restoring the last closed tab brings back. */
internal sealed interface RestoreChoice {
    /** The private tabs of the last close, which the undo snackbar still offers. */
    data object Undo : RestoreChoice

    /** A normal tab, through [ClosedTabReopener]: the ones undo still offers first, then the recently closed ones. */
    data object Reopen : RestoreChoice

    /** Nothing: no tab was closed in this browsing mode. */
    data object None : RestoreChoice
}

/**
 * What restoring the last closed tab brings back in [private] or normal browsing, from the tabs undo can still bring
 * back ([undoTabs]) and the recently closed ones ([closedTabs]). Normal browsing never brings back private tabs, and
 * private browsing never normal ones.
 */
internal fun restoreChoiceOf(private: Boolean, undoTabs: List<TabState>, closedTabs: List<TabState>): RestoreChoice =
    when {
        private -> if (undoTabs.isNotEmpty() && undoTabs.all { it.private }) RestoreChoice.Undo else RestoreChoice.None
        undoTabs.any { !it.private } || closedTabs.any { !it.private } -> RestoreChoice.Reopen
        else -> RestoreChoice.None
    }
