/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.lib.state.ext.observeAsComposableState
import mozilla.components.support.utils.ext.getActivityWindow
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.components.appstate.AppAction.PrivateBrowsingLockAction
import org.mozilla.fenix.dejavu.actions.RowAction
import org.mozilla.fenix.dejavu.actions.SwipeActions
import org.mozilla.fenix.dejavu.actions.TabAction
import org.mozilla.fenix.dejavu.browser.closeOnMiddleClick
import org.mozilla.fenix.dejavu.browser.tabZoomTarget
import org.mozilla.fenix.dejavu.discover.NewThing
import org.mozilla.fenix.dejavu.discover.NewThings
import org.mozilla.fenix.dejavu.discover.newDot
import org.mozilla.fenix.dejavu.discover.rememberUnseenNewThings
import org.mozilla.fenix.dejavu.settings.SidebarLook
import org.mozilla.fenix.dejavu.ui.DejavuDialog
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.ui.DejavuDropdownMenu
import org.mozilla.fenix.dejavu.ui.DejavuMenuItem
import org.mozilla.fenix.dejavu.ui.TapIcon
import org.mozilla.fenix.dejavu.ui.iconPainter
import org.mozilla.fenix.dejavu.ui.rememberIconTaps
import org.mozilla.fenix.dejavu.ui.rememberUnlockPrompt
import org.mozilla.fenix.dejavu.workspaces.WorkspaceTheme
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.settings.biometric.ext.isAuthenticatorAvailable

/** Key of the private workspace page. Workspace IDs are braced UUIDs, so it cannot clash with one. */
internal const val PRIVATE_PAGE_KEY = "private"

/** Background of the private workspace, in the purple of Firefox's private browsing. */
internal val privateWorkspaceTheme = WorkspaceTheme(
    colors = listOf(0xFF7542E5.toInt(), 0xFF25003E.toInt()),
    opacity = 0.35f,
    texture = 0.2f,
)

/**
 * Keeps the window out of screenshots, screen recordings and the recent apps view while [secure], like Fenix keeps its
 * list of private tabs, unless the user allows screenshots in private browsing. It only ever clears what it set.
 */
@Composable
internal fun SecureWindowWhile(secure: Boolean) {
    val context = LocalContext.current
    // Firefox clears the flag as it leaves private browsing, so it is set again after each change of mode.
    val mode by context.components.appStore.observeAsComposableState { it.mode }
    LaunchedEffect(secure, mode) {
        val window = context.getActivityWindow() ?: return@LaunchedEffect
        if (secure && !context.components.settings.shouldSecureModeBeOverridden) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            windowSecuredHere = true
        } else if (windowSecuredHere) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            windowSecuredHere = false
        }
    }
}

private const val PRIVATE_LIST_KEY = "private"

// Rows before the first tab: the header, the divider and New Tab.
private const val FIRST_PRIVATE_TAB_INDEX = 3

/** Whether [SecureWindowWhile] set the window's secure flag, which it clears once nothing private shows anymore. */
private var windowSecuredHere = false

/**
 * The private tabs, shown as a workspace of their own while any are open. It cannot hold pinned tabs, folders or
 * essentials, and is not saved: it goes away with its last tab, once [onEmptied] says its rows poured away. A closing
 * tab pours into its close button, and Close all pours them all into itself, see [RowMotions].
 */
@Composable
internal fun PrivateWorkspacePage(
    look: SidebarLook,
    tabs: List<TabSessionState>,
    selectedTabId: String?,
    onTabClick: (TabSessionState) -> Unit,
    onCloseTab: (TabSessionState) -> Unit,
    onNewTab: () -> Unit,
    onCloseAll: () -> Unit,
    onEmptied: () -> Unit,
    swipeActions: SwipeActions = SwipeActions(),
) {
    var editing by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val close = RowAction.BuiltIn(TabAction.CLOSE)
    val motions = rememberRowMotions()

    // Private tabs can only be closed, so only a way set to Close swipes them, and their rows away.
    fun swipeClose(tab: TabSessionState, configured: RowAction?): SwipeOption? =
        SwipeOption(icon = TabAction.CLOSE.icon, closes = true, ends = SwipeEnd.AWAY) {
            motions.swiped(tab.id)
            onCloseTab(tab)
        }.takeIf { configured == close }

    val plan = motions.plan(
        rows = tabs.associate { it.id to setOf(it.id) },
        openTabIds = tabs.mapTo(mutableSetOf()) { it.id },
        reopenedTabId = null,
    )
    SideEffect { motions.start(plan, flights = false) }
    val placement = motions.placementSpec(plan)
    if (tabs.isEmpty()) {
        LaunchedEffect(Unit) {
            snapshotFlow { motions.isPlaying }.first { !it }
            onEmptied()
        }
    }
    val listState = rememberHomeListState(PRIVATE_LIST_KEY)
    LaunchedEffect(Unit) {
        val index = tabs.indexOfFirst { it.id == selectedTabId }.takeIf { it >= 0 } ?: return@LaunchedEffect
        listState.revealWhenShown(FIRST_PRIVATE_TAB_INDEX + index)
    }
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            item(key = "header") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = null)
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp),
                ) {
                    // Like the name of a workspace, the name opens its settings.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { editing = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            painter = iconPainter(R.drawable.dejavu_ic_private_tab_24),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.dejavu_private_workspace),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = {
                            motions.clearTapped()
                            onCloseAll()
                        },
                        modifier = Modifier.motionButton(motions, MotionButton.CLEAR),
                    ) {
                        Icon(
                            painter = iconPainter(iconsR.drawable.mozac_ic_delete_24),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.dejavu_private_close_all),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Box {
                        val privacyNew = NewThing.WORKSPACE_PRIVACY in rememberUnseenNewThings()
                        SmallIconButton(
                            icon = iconsR.drawable.mozac_ic_ellipsis_vertical_24,
                            description = R.string.dejavu_workspace_menu,
                            modifier = Modifier.newDot(privacyNew),
                        ) {
                            menuOpen = true
                        }
                        DejavuDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DejavuMenuItem(
                                text = stringResource(R.string.dejavu_new_private_tab),
                                onClick = {
                                    menuOpen = false
                                    onNewTab()
                                },
                            )
                            DejavuMenuItem(
                                text = stringResource(R.string.dejavu_workspace_edit),
                                onClick = {
                                    menuOpen = false
                                    editing = true
                                },
                                isNew = privacyNew,
                            )
                        }
                    }
                }
            }
            item(key = "divider") {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = null)
                        .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                )
            }
            item(key = "new_tab") {
                val taps = rememberIconTaps()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = null)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            taps.tap()
                            onNewTab()
                        }
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                ) {
                    TapIcon(
                        icon = R.drawable.dejavu_ic_new_tab_24,
                        taps = taps,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp).padding(start = 3.dp),
                    )
                    Spacer(Modifier.width(19.dp))
                    Text(
                        text = stringResource(R.string.dejavu_new_private_tab),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(tabs, key = { it.id }) { tab ->
                TabRow(
                    title = tab.displayTitle,
                    url = tab.content.url,
                    depth = 0,
                    container = null,
                    isAwake = tab.isAwake,
                    isCurrent = tab.id == selectedTabId,
                    isSplit = false,
                    selection = null,
                    actions = listOf(close),
                    onAction = { onCloseTab(tab) },
                    onClick = { onTabClick(tab) },
                    isPrivate = true,
                    icon = tab.content.icon,
                    swipeRight = swipeClose(tab, swipeActions.right),
                    swipeLeft = swipeClose(tab, swipeActions.left),
                    look = look,
                    modifier = Modifier
                        .animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = null)
                        .motionRow(motions, tab.id)
                        .tabZoomTarget(tab.id)
                        .closeOnMiddleClick { onCloseTab(tab) },
                )
            }
        }
        RowMotionsOverlay(motions, modifier = Modifier.matchParentSize().padding(horizontal = 8.dp))
    }
    if (editing) PrivateWorkspaceDialog(onDismiss = { editing = false })
}

/**
 * The settings of the private workspace: whether it locks, Firefox's lock of private tabs, which asks for the
 * fingerprint, face or screen lock to turn on or off, as Firefox's settings do.
 */
@Composable
private fun PrivateWorkspaceDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settings = context.components.settings
    val appStore = context.components.appStore
    val prompt = rememberUnlockPrompt()
    var locked by remember { mutableStateOf(settings.privateBrowsingModeLocked) }
    val canLock = remember { BiometricManager.from(context).isAuthenticatorAvailable() }
    val privacyNew = NewThing.WORKSPACE_PRIVACY in rememberUnseenNewThings()
    DisposableEffect(Unit) {
        onDispose { NewThings.seen(context, NewThing.WORKSPACE_PRIVACY) }
    }
    DejavuDialog(
        title = stringResource(R.string.dejavu_workspace_edit),
        onDismissRequest = onDismiss,
        buttons = { DejavuDialogButton(text = stringResource(R.string.dejavu_done), onClick = onDismiss) },
    ) {
        Text(
            text = stringResource(R.string.preferences_category_privacy_security),
            style = MaterialTheme.typography.labelLarge,
        )
        SwitchRow(
            label = stringResource(R.string.dejavu_workspace_lock),
            description = stringResource(R.string.dejavu_workspace_lock_summary),
            checked = locked,
            enabled = canLock || locked,
            isNew = privacyNew,
            onChange = { lock ->
                val title = if (lock) R.string.pbm_authentication_enable_lock else R.string.pbm_authentication_disable_lock
                prompt.ask(context.getString(title)) {
                    settings.privateBrowsingModeLocked = lock
                    if (lock) settings.allowScreenshotsInPrivateMode = false
                    locked = lock
                    // Turned on here, the private tabs stay open until the user leaves them.
                    appStore.dispatch(PrivateBrowsingLockAction.UpdatePrivateBrowsingLock(isLocked = false))
                }
            },
        )
    }
}
