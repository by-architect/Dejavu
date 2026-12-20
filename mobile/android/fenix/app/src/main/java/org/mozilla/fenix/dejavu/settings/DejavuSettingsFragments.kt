/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Bundle
import android.os.StrictMode
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import kotlinx.coroutines.launch
import mozilla.components.compose.base.button.FilledButton
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.compose.list.IconListItem
import org.mozilla.fenix.compose.list.SwitchListItem
import org.mozilla.fenix.dejavu.actions.ActionIcon
import org.mozilla.fenix.dejavu.actions.ActionPlace
import org.mozilla.fenix.dejavu.actions.CustomAction
import org.mozilla.fenix.dejavu.actions.RowAction
import org.mozilla.fenix.dejavu.actions.ShareTarget
import org.mozilla.fenix.dejavu.actions.SwipeActions
import org.mozilla.fenix.dejavu.actions.SwipeDirection
import org.mozilla.fenix.dejavu.actions.fits
import org.mozilla.fenix.dejavu.actions.icon
import org.mozilla.fenix.dejavu.actions.label
import org.mozilla.fenix.dejavu.actions.rememberActionPainter
import org.mozilla.fenix.dejavu.actions.rememberShareAppIcon
import org.mozilla.fenix.dejavu.actions.shareTarget
import org.mozilla.fenix.dejavu.actions.swipeActionOf
import org.mozilla.fenix.dejavu.actions.swipeChoices
import org.mozilla.fenix.dejavu.actions.swipes
import org.mozilla.fenix.dejavu.browser.TabSleepMiddleware
import org.mozilla.fenix.dejavu.containers.ContainerIcon
import org.mozilla.fenix.dejavu.containers.ContainerPick
import org.mozilla.fenix.dejavu.containers.ContainerRecord
import org.mozilla.fenix.dejavu.containers.ContainerRemover
import org.mozilla.fenix.dejavu.containers.DejavuContainerStorage
import org.mozilla.fenix.dejavu.containers.NoContainerIcon
import org.mozilla.fenix.dejavu.containers.TemporaryContainerIcon
import org.mozilla.fenix.dejavu.containers.color
import org.mozilla.fenix.dejavu.containers.drawable
import org.mozilla.fenix.dejavu.discover.NewThing
import org.mozilla.fenix.dejavu.discover.NewThings
import org.mozilla.fenix.dejavu.discover.rememberUnseenNewThings
import org.mozilla.fenix.dejavu.menu.ActionsBarLayout
import org.mozilla.fenix.dejavu.menu.menuKey
import org.mozilla.fenix.dejavu.shortcuts.KeyCombo
import org.mozilla.fenix.dejavu.shortcuts.KeyboardShortcuts
import org.mozilla.fenix.dejavu.shortcuts.ShortcutAction
import org.mozilla.fenix.dejavu.sync.workspaceIconText
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialog
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.ui.LocalPopupTheme
import org.mozilla.fenix.dejavu.ui.iconPainter
import org.mozilla.fenix.dejavu.ui.workspacePopupTheme
import org.mozilla.fenix.dejavu.workspaces.WorkspaceLock
import org.mozilla.fenix.dejavu.workspaces.WorkspaceLockTime
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.e2e.SystemInsetsPaddedFragment
import org.mozilla.fenix.ext.requireComponents
import org.mozilla.fenix.ext.showToolbar
import org.mozilla.fenix.theme.FirefoxTheme

/**
 * Base for the Dejavu settings screens: a Compose screen below the settings toolbar.
 */
abstract class DejavuComposeFragment(@param:StringRes private val defaultTitle: Int) :
    Fragment(), SystemInsetsPaddedFragment {
    /** Title of the settings toolbar. */
    @get:StringRes
    protected open val title: Int
        get() = defaultTitle

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                FirefoxTheme {
                    // Dialogs and menus take on the look of the workspace shown on the home screen.
                    val repository = remember { workspaceRepository() }
                    val workspaces by repository.state.collectAsState()
                    val popupTheme = workspacePopupTheme(workspaces.activeWorkspaceId)
                    CompositionLocalProvider(LocalPopupTheme provides popupTheme) {
                        // On a wide window the settings stay at their widest and in the middle.
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            Box(Modifier.widthIn(max = SettingsLayout.MAX_CONTENT_WIDTH_DP.dp).fillMaxSize()) {
                                DejavuScreen()
                            }
                        }
                    }
                }
            }
        }

    override fun onResume() {
        super.onResume()
        showToolbar(getString(title))
    }

    /** The screen below the toolbar. Not named `Content` so it cannot resolve to [ComposeView.Content]. */
    @Composable
    abstract fun DejavuScreen()
}

/** A place whose buttons are chosen on a screen of their own in the tab actions settings. */
enum class ActionList(
    val place: ActionPlace,
    @param:DrawableRes val icon: Int,
    @param:StringRes val hint: Int,
    @param:StringRes val note: Int? = null,
) {
    PINNED(
        ActionPlace.PINNED_ROWS,
        iconsR.drawable.mozac_ic_pin_24,
        R.string.dejavu_settings_pinned_actions_hint,
        R.string.dejavu_settings_close_pinned_hint,
    ),
    UNPINNED(ActionPlace.UNPINNED_ROWS, R.drawable.dejavu_ic_tabs_24, R.string.dejavu_settings_unpinned_actions_hint),
    FOLDERS(
        ActionPlace.FOLDER_ROWS,
        iconsR.drawable.mozac_ic_folder_24,
        R.string.dejavu_settings_folder_actions_hint,
        R.string.dejavu_settings_close_pinned_hint,
    ),
    SELECTION(ActionPlace.SELECTION, iconsR.drawable.mozac_ic_select_all_24, R.string.dejavu_settings_all_actions_hint),
}

/**
 * Every action in one list, the user's own included, with where each one shows. Tapping an action chooses its places;
 * the rows and the selection bar can also be set up on screens of their own, and what swiping a tab runs each way.
 */
class DejavuTabActionsFragment : DejavuComposeFragment(R.string.dejavu_settings_tab_actions) {
    @Composable
    override fun DejavuScreen() {
        val settings = remember { dejavuSettings() }
        val customActions by settings.customActions.collectAsState()
        val placements = rememberPlacements(settings)
        val actions = RowAction.all(customActions)
        val swipeRightKey by settings.swipeRightKey.collectAsState()
        val swipeLeftKey by settings.swipeLeftKey.collectAsState()
        val swipes = SwipeActions(
            right = swipeActionOf(swipeRightKey, customActions),
            left = swipeActionOf(swipeLeftKey, customActions),
        )
        var choosing by remember { mutableStateOf<RowAction?>(null) }
        var choosingSwipe by remember { mutableStateOf<SwipeDirection?>(null) }
        // New in 4.2: the orange dot stays on the swipe actions while this screen shows, and goes once it is left.
        val context = LocalContext.current
        val swipesNew = NewThing.SWIPE_ACTIONS in rememberUnseenNewThings()
        DisposableEffect(Unit) {
            onDispose { NewThings.seen(context, NewThing.SWIPE_ACTIONS) }
        }

        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingsHint(stringResource(R.string.dejavu_settings_tab_actions_hint))
            FilledButton(
                text = stringResource(R.string.dejavu_custom_action_add),
                icon = iconPainter(iconsR.drawable.mozac_ic_plus_24),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                onClick = { openEditor(null) },
            )
            SettingsHeader(stringResource(R.string.dejavu_settings_where_actions_show))
            ActionList.entries.forEachIndexed { index, list ->
                IconListItem(
                    label = stringResource(list.place.label),
                    description = placeSummary(list.place, placements, customActions),
                    beforeIconPainter = iconPainter(list.icon),
                    modifier = Modifier.settingsCard(index, ActionList.entries.size),
                    onClick = { openList(list) },
                )
            }
            SettingsHeader(stringResource(R.string.dejavu_settings_swipe_actions), isNew = swipesNew)
            SwipeDirection.entries.forEachIndexed { index, direction ->
                IconListItem(
                    label = stringResource(direction.label),
                    description = swipes.of(direction)?.label
                        ?: stringResource(R.string.dejavu_settings_swipe_switch_workspaces),
                    beforeIconPainter = iconPainter(direction.icon),
                    modifier = Modifier.settingsCard(index, SwipeDirection.entries.size),
                    onClick = { choosingSwipe = direction },
                )
            }
            SettingsHint(stringResource(R.string.dejavu_settings_swipe_actions_hint))
            SettingsHeader(stringResource(R.string.dejavu_settings_all_actions))
            actions.forEachIndexed { index, action ->
                val places = ActionPlace.entries.filter { placements.isIn(action, it) }.map { it.label } +
                    SwipeDirection.entries.filter { swipes.of(it)?.key == action.key }.map { it.label }
                val actionIcon = rememberActionPainter(action.icon, action.shareTarget)
                IconListItem(
                    label = action.label,
                    description = if (places.isEmpty()) {
                        stringResource(R.string.dejavu_settings_action_places_none)
                    } else {
                        places.map { stringResource(it) }.joinToString(", ")
                    },
                    beforeIconPainter = actionIcon.painter,
                    beforeIconTint = actionIcon.tint(ListItemDefaults.colors().leadingIconColor),
                    modifier = Modifier.settingsCard(index, actions.size),
                    onClick = { choosing = action },
                )
            }
            Spacer(Modifier.height(24.dp))
        }

        choosing?.let { action ->
            ActionPlacesDialog(
                action = action,
                placements = placements,
                swipes = swipes,
                onPlace = { place, shown -> settings.setPlaced(action, place, shown) },
                onSwipe = { direction, on -> settings.setSwipeAction(direction, action.key.takeIf { on }) },
                onEdit = (action as? RowAction.Custom)?.let { custom ->
                    {
                        choosing = null
                        openEditor(custom.action.id)
                    }
                },
                onDismiss = { choosing = null },
            )
        }

        choosingSwipe?.let { direction ->
            SwipeActionDialog(
                direction = direction,
                chosenKey = swipes.of(direction)?.key,
                choices = swipeChoices(customActions),
                onChoose = { key ->
                    settings.setSwipeAction(direction, key)
                    choosingSwipe = null
                },
                onDismiss = { choosingSwipe = null },
            )
        }
    }

    private fun openList(list: ActionList) {
        findNavController().slideTo(
            R.id.dejavuActionListFragment,
            Bundle().apply { putString(DejavuActionListFragment.ARG_LIST, list.name) },
        )
    }

    private fun openEditor(actionId: String?) {
        findNavController().slideTo(
            R.id.dejavuCustomActionFragment,
            Bundle().apply { putString(DejavuCustomActionFragment.ARG_ACTION_ID, actionId) },
        )
    }
}

/** Chooses the buttons of the rows of one [ActionList], or the actions of the selection bar, from every action. */
class DejavuActionListFragment : DejavuComposeFragment(R.string.dejavu_settings_tab_actions) {
    private val list: ActionList
        get() = arguments?.getString(ARG_LIST)?.let { name -> ActionList.entries.firstOrNull { it.name == name } }
            ?: ActionList.SELECTION

    override val title: Int
        get() = list.place.label

    @Composable
    override fun DejavuScreen() {
        val settings = remember { dejavuSettings() }
        val place = list.place

        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (place == ActionPlace.SELECTION) {
                SettingsHint(stringResource(list.hint))
                SettingsHeader(stringResource(R.string.dejavu_settings_actions))
            } else {
                SettingsHint(
                    listOfNotNull(
                        stringResource(list.hint, DejavuSettings.MAX_ROW_ACTIONS),
                        list.note?.let { stringResource(it) },
                    ).joinToString("\n\n"),
                )
                SettingsHeader(stringResource(R.string.dejavu_settings_buttons))
            }
            ActionCheckboxes(settings, place)
            Spacer(Modifier.height(24.dp))
        }
    }

    companion object {
        /** Name of the [ActionList] to show. */
        const val ARG_LIST = "list"
    }
}

/** What [place] shows: its buttons, or how many actions the selection bar has. */
@Composable
private fun placeSummary(place: ActionPlace, placements: Placements, customActions: List<CustomAction>): String {
    val available = RowAction.available(place, customActions)
    if (place == ActionPlace.SELECTION) {
        return stringResource(
            R.string.dejavu_settings_all_actions_summary,
            available.count { placements.isIn(it, place) },
            available.size,
        )
    }
    val shown = available.filter { placements.isIn(it, place) }.take(DejavuSettings.MAX_ROW_ACTIONS)
    return if (shown.isEmpty()) {
        stringResource(R.string.dejavu_settings_no_buttons)
    } else {
        shown.map { it.label }.joinToString(", ")
    }
}

@Composable
internal fun SelectionActionsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { DejavuSettings.get(context) }
    DejavuDialog(
        title = stringResource(ActionPlace.SELECTION.label),
        icon = iconsR.drawable.mozac_ic_edit_24,
        onDismissRequest = onDismiss,
        buttons = {
            DejavuDialogButton(
                text = stringResource(R.string.dejavu_done),
                onClick = onDismiss,
                style = DejavuButtonStyle.Primary,
            )
        },
    ) {
        ActionCheckboxes(settings, ActionPlace.SELECTION, inDialog = true)
    }
}

@Composable
private fun ActionCheckboxes(settings: DejavuSettings, place: ActionPlace, inDialog: Boolean = false) {
    val customActions by settings.customActions.collectAsState()
    val actions = RowAction.available(place, customActions)
    val placements = rememberPlacements(settings)
    actions.forEachIndexed { index, action ->
        val checked = placements.isIn(action, place)
        PlaceRow(
            label = action.label,
            checked = checked,
            enabled = checked || !placements.isFull(place),
            modifier = if (inDialog) Modifier else Modifier.settingsCard(index, actions.size),
            onChange = { settings.setPlaced(action, place, it) },
        )
    }
}

/** Where every action is shown right now. */
private class Placements(
    private val rows: Map<ActionPlace, List<String>>,
    private val hiddenSelection: Set<String>,
    private val menu: Set<String>,
    private val bar: List<String>,
) {
    fun isIn(action: RowAction, place: ActionPlace): Boolean = action.fits(place) && when (place) {
        ActionPlace.SELECTION -> action.key !in hiddenSelection
        ActionPlace.MORE_MENU -> action.menuKey in menu
        ActionPlace.ACTIONS_BAR -> action.menuKey in bar
        else -> action.key in rows[place].orEmpty()
    }

    /** Whether [place] has no room for one more action. */
    fun isFull(place: ActionPlace): Boolean = when {
        place.isRow -> rows[place].orEmpty().size >= DejavuSettings.MAX_ROW_ACTIONS
        place == ActionPlace.ACTIONS_BAR -> bar.size >= ActionsBarLayout.MAX_BUTTONS
        else -> false
    }
}

@Composable
private fun rememberPlacements(settings: DejavuSettings): Placements {
    val pinned by settings.rowKeys(ActionPlace.PINNED_ROWS).collectAsState()
    val unpinned by settings.rowKeys(ActionPlace.UNPINNED_ROWS).collectAsState()
    val folders by settings.rowKeys(ActionPlace.FOLDER_ROWS).collectAsState()
    val hidden by settings.hiddenSelectionKeys.collectAsState()
    val menuRows by settings.moreMenuRows.collectAsState()
    val bar by settings.actionsBarKeys.collectAsState()
    return Placements(
        rows = mapOf(
            ActionPlace.PINNED_ROWS to pinned,
            ActionPlace.UNPINNED_ROWS to unpinned,
            ActionPlace.FOLDER_ROWS to folders,
        ),
        hiddenSelection = hidden,
        menu = menuRows.flatten().toSet(),
        bar = bar,
    )
}

/** Shows [action] in [place], or stops showing it there. */
private fun DejavuSettings.setPlaced(action: RowAction, place: ActionPlace, shown: Boolean) {
    when (place) {
        ActionPlace.SELECTION -> setSelectionAction(action.key, enabled = shown)
        ActionPlace.MORE_MENU -> action.menuKey?.let { if (shown) addToMoreMenu(it) else removeFromMoreMenu(it) }
        ActionPlace.ACTIONS_BAR -> action.menuKey?.let { if (shown) addToActionsBar(it) else removeFromActionsBar(it) }
        else -> setRowAction(place, key = action.key, enabled = shown)
    }
}

/**
 * Chooses every place [action] shows in, and the ways swiping a tab runs it, which each run one action of all. A custom
 * action can be edited from here too, with [onEdit].
 */
@Suppress("LongParameterList")
@Composable
private fun ActionPlacesDialog(
    action: RowAction,
    placements: Placements,
    swipes: SwipeActions,
    onPlace: (ActionPlace, Boolean) -> Unit,
    onSwipe: (SwipeDirection, Boolean) -> Unit,
    onEdit: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    DejavuDialog(
        title = action.label,
        icon = action.icon,
        iconImage = rememberShareAppIcon(action.shareTarget),
        onDismissRequest = onDismiss,
        buttons = {
            if (onEdit != null) DejavuDialogButton(text = stringResource(R.string.dejavu_menu_edit), onClick = onEdit)
            DejavuDialogButton(
                text = stringResource(R.string.dejavu_done),
                onClick = onDismiss,
                style = DejavuButtonStyle.Primary,
            )
        },
    ) {
        ActionPlace.entries.forEach { place ->
            val checked = placements.isIn(action, place)
            val fits = action.fits(place)
            val full = !checked && placements.isFull(place)
            PlaceRow(
                label = stringResource(place.label),
                note = when {
                    !fits -> stringResource(R.string.dejavu_settings_action_place_unavailable)
                    full -> stringResource(R.string.dejavu_settings_action_place_full)
                    else -> null
                },
                checked = checked,
                enabled = fits && !full,
                onChange = { onPlace(place, it) },
            )
        }
        SwipeDirection.entries.forEach { direction ->
            PlaceRow(
                label = stringResource(direction.label),
                note = stringResource(R.string.dejavu_settings_action_place_unavailable).takeUnless { action.swipes },
                checked = swipes.of(direction)?.key == action.key,
                enabled = action.swipes,
                onChange = { onSwipe(direction, it) },
            )
        }
    }
}

/** Chooses what swiping the row of a tab [direction] runs: one of the [choices], or turning to the next workspace. */
@Composable
private fun SwipeActionDialog(
    direction: SwipeDirection,
    chosenKey: String?,
    choices: List<RowAction>,
    onChoose: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    DejavuDialog(
        title = stringResource(direction.label),
        icon = direction.icon,
        onDismissRequest = onDismiss,
        buttons = { DejavuDialogButton(text = stringResource(R.string.dejavu_cancel), onClick = onDismiss) },
    ) {
        SwipeChoiceRow(
            label = stringResource(R.string.dejavu_settings_swipe_switch_workspaces),
            note = null,
            icon = null,
            selected = chosenKey == null,
            onClick = { onChoose(null) },
        )
        choices.forEach { action ->
            SwipeChoiceRow(
                label = action.label,
                note = swipeNote(action),
                icon = action.icon,
                share = action.shareTarget,
                selected = action.key == chosenKey,
                onClick = { onChoose(action.key) },
            )
        }
    }
}

/** Which tabs [action] runs on when swiped, when it is not all of them. */
@Composable
private fun swipeNote(action: RowAction): String? = when {
    !action.fits(ActionPlace.PINNED_ROWS) -> stringResource(R.string.dejavu_settings_unpinned_tabs)
    !action.fits(ActionPlace.UNPINNED_ROWS) -> stringResource(R.string.dejavu_settings_pinned_tabs)
    else -> null
}

@Suppress("LongParameterList")
@Composable
private fun SwipeChoiceRow(
    label: String,
    note: String?,
    @DrawableRes icon: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    share: ShareTarget? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(horizontal = 8.dp))
        Box(modifier = Modifier.size(24.dp)) {
            if (icon != null) {
                ActionIcon(icon = icon, share = share, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (note != null) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PlaceRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .alpha(if (enabled) 1f else PLACE_DISABLED_ALPHA)
            .padding(end = 12.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.width(48.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(text = label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (note != null) {
                Text(text = note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private const val PLACE_DISABLED_ALPHA = 0.6f

/** Lists, adds, edits and deletes containers. */
class DejavuContainersFragment : DejavuComposeFragment(R.string.dejavu_settings_containers) {
    @Composable
    override fun DejavuScreen() {
        val storage = remember { DejavuContainerStorage.get(requireContext()) }
        val settings = remember { dejavuSettings() }
        val essentialsPerContainer by settings.essentialsPerContainer.collectAsState()
        val temporaryByDefault by settings.temporaryContainersByDefault.collectAsState()
        val records by storage.records.collectAsState()
        val containers = records?.filterNot { it.showsAsTemporary }
        val scope = rememberCoroutineScope()
        var editing by remember { mutableStateOf<ContainerRecord?>(null) }
        var adding by remember { mutableStateOf(false) }
        var deleting by remember { mutableStateOf<ContainerRecord?>(null) }
        LaunchedEffect(Unit) { storage.load() }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item {
                SettingsHint(stringResource(R.string.dejavu_settings_containers_hint))
            }
            item {
                SwitchListItem(
                    label = stringResource(R.string.dejavu_temporary_by_default),
                    description = stringResource(R.string.dejavu_temporary_by_default_summary),
                    maxLabelLines = Int.MAX_VALUE,
                    maxDescriptionLines = Int.MAX_VALUE,
                    checked = temporaryByDefault,
                    showSwitchAfter = true,
                    modifier = Modifier.settingsCard(index = 0, count = 2),
                    onClick = settings::setTemporaryContainersByDefault,
                )
            }
            item {
                SwitchListItem(
                    label = stringResource(R.string.dejavu_essentials_per_container),
                    description = stringResource(R.string.dejavu_essentials_per_container_summary),
                    maxLabelLines = Int.MAX_VALUE,
                    maxDescriptionLines = Int.MAX_VALUE,
                    checked = essentialsPerContainer,
                    showSwitchAfter = true,
                    modifier = Modifier.settingsCard(index = 1, count = 2),
                    onClick = settings::setEssentialsPerContainer,
                )
            }
            val containerRows = containers.orEmpty().size + 1
            itemsIndexed(containers.orEmpty(), key = { _, record -> record.contextId }) { index, record ->
                IconListItem(
                    label = record.name,
                    beforeIconPainter = iconPainter(record.icon.drawable),
                    beforeIconTint = record.color.color,
                    modifier = Modifier.settingsCard(index, containerRows),
                    onClick = { editing = record },
                )
            }
            item {
                IconListItem(
                    label = stringResource(R.string.dejavu_container_add),
                    beforeIconPainter = iconPainter(iconsR.drawable.mozac_ic_plus_24),
                    modifier = Modifier.settingsCard(containerRows - 1, containerRows),
                    onClick = { adding = true },
                )
            }
        }

        if (adding || editing != null) {
            ContainerEditorDialog(
                record = editing,
                onSave = { name, color, icon ->
                    val contextId = editing?.contextId
                    scope.launch { storage.saveContainer(contextId, name, color, icon) }
                    adding = false
                    editing = null
                },
                onDelete = {
                    deleting = editing
                    editing = null
                },
                onDismiss = {
                    adding = false
                    editing = null
                },
            )
        }

        deleting?.let { record ->
            DeleteContainerDialog(
                record = record,
                otherContainers = containers.orEmpty().filter { it.contextId != record.contextId },
                onConfirm = { removal ->
                    ContainerRemover(requireComponents, WorkspaceRepository.peek()).remove(record, removal)
                    deleting = null
                },
                onDismiss = { deleting = null },
            )
        }
    }
}

/**
 * Chooses how long a tab stays awake after it was last looked at, and how many tabs stay awake at once, see
 * [TabSleepMiddleware].
 */
class DejavuTabSleepFragment : DejavuComposeFragment(R.string.dejavu_settings_tab_sleep) {
    @Composable
    override fun DejavuScreen() {
        val settings = remember { dejavuSettings() }
        val minutes by settings.tabSleepMinutes.collectAsState()
        val limit by settings.awakeTabLimit.collectAsState()
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingsHint(stringResource(R.string.dejavu_tab_sleep_hint))
            SettingsHeader(stringResource(R.string.dejavu_tab_sleep_when))
            SLEEP_CHOICES.forEachIndexed { index, choice ->
                SettingsChoiceRow(
                    label = when (choice) {
                        0 -> stringResource(R.string.dejavu_tab_sleep_never)
                        MINUTES_PER_HOUR -> stringResource(R.string.dejavu_tab_sleep_after_hour)
                        else -> pluralStringResource(R.plurals.dejavu_tab_sleep_after_minutes, choice, choice)
                    },
                    selected = minutes == choice,
                    modifier = Modifier.settingsCard(index, SLEEP_CHOICES.size),
                    onClick = { settings.setTabSleepMinutes(choice) },
                )
            }
            SettingsHeader(stringResource(R.string.dejavu_tab_sleep_limit))
            AWAKE_LIMITS.forEachIndexed { index, (choice, label) ->
                SettingsChoiceRow(
                    label = stringResource(label),
                    selected = limit == choice,
                    modifier = Modifier.settingsCard(index, AWAKE_LIMITS.size),
                    onClick = { settings.setAwakeTabLimit(choice) },
                )
            }
            SettingsHint(stringResource(R.string.dejavu_tab_sleep_limit_hint))
            Spacer(Modifier.height(8.dp))
        }
    }

    internal companion object {
        private const val MINUTES_PER_HOUR = 60
        private val SLEEP_CHOICES = listOf(10, DejavuSettings.DEFAULT_TAB_SLEEP_MINUTES, MINUTES_PER_HOUR, 0)

        /** The limits of awake tabs to choose from, 0 for none, with their labels. */
        val AWAKE_LIMITS = listOf(
            3 to R.string.dejavu_tab_sleep_limit_3,
            6 to R.string.dejavu_tab_sleep_limit_6,
            10 to R.string.dejavu_tab_sleep_limit_10,
            20 to R.string.dejavu_tab_sleep_limit_20,
            0 to R.string.dejavu_tab_sleep_no_limit,
        )
    }
}

/** Chooses when the locked workspaces the user unlocked lock again, see [WorkspaceLock]. */
class DejavuWorkspaceLockFragment : DejavuComposeFragment(R.string.dejavu_settings_workspace_lock) {
    @Composable
    override fun DejavuScreen() {
        val settings = remember { dejavuSettings() }
        val context = LocalContext.current
        val chosen by settings.workspaceLockTime.collectAsState()
        val choices = WorkspaceLockTime.entries
        LaunchedEffect(Unit) { NewThings.seen(context, NewThing.WORKSPACE_LOCK) }
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingsHint(stringResource(R.string.dejavu_workspace_lock_hint))
            SettingsHeader(stringResource(R.string.dejavu_workspace_lock_when))
            choices.forEachIndexed { index, choice ->
                SettingsChoiceRow(
                    label = workspaceLockLabel(context, choice),
                    selected = chosen == choice,
                    modifier = Modifier.settingsCard(index, choices.size),
                    onClick = { settings.setWorkspaceLockTime(choice) },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** How [time] reads in the settings, like "5 minutes after you leave Dejavu", the time in the words of the language. */
internal fun workspaceLockLabel(context: Context, time: WorkspaceLockTime): String = when (time) {
    WorkspaceLockTime.SWITCH -> context.getString(R.string.dejavu_workspace_lock_on_switch)
    WorkspaceLockTime.LEAVE -> context.getString(R.string.dejavu_workspace_lock_on_leave)
    WorkspaceLockTime.CLOSE -> context.getString(R.string.dejavu_workspace_lock_on_close)
    else -> {
        val minutes = (time.awayMillis ?: 0L) / MILLIS_PER_MINUTE
        val away = MeasureFormat.getInstance(context.resources.configuration.locales[0], MeasureFormat.FormatWidth.WIDE)
            .format(Measure(minutes, MeasureUnit.MINUTE))
        context.getString(R.string.dejavu_workspace_lock_after, away)
    }
}

private const val MILLIS_PER_MINUTE = 60_000L

/** Chooses the workspace and container that links from other apps open in. */
class DejavuExternalLinksFragment : DejavuComposeFragment(R.string.dejavu_settings_external_links) {
    @Composable
    override fun DejavuScreen() {
        val settings = remember { dejavuSettings() }
        val repository = remember {
            requireComponents.strictMode.allowViolation(StrictMode::allowThreadDiskReads) {
                WorkspaceRepository.get(requireContext())
            }
        }
        val storage = remember { DejavuContainerStorage.get(requireContext()) }
        val workspaces by repository.state.collectAsState()
        val records by storage.records.collectAsState()
        val workspaceId by settings.externalLinkWorkspaceId.collectAsState()
        val container by settings.externalLinkContainer.collectAsState()
        LaunchedEffect(Unit) { storage.load() }
        val chosenWorkspace = workspaces.workspaces.firstOrNull { it.id == workspaceId }
        val fenixSettings = requireComponents.settings
        var openInPrivate by remember { mutableStateOf(fenixSettings.openLinksInAPrivateTab) }
        val ask by settings.externalLinkAsk.collectAsState()

        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingsHint(stringResource(R.string.dejavu_external_links_hint))
            SwitchListItem(
                label = stringResource(R.string.dejavu_external_links_private),
                description = stringResource(R.string.dejavu_external_links_private_summary),
                maxLabelLines = Int.MAX_VALUE,
                maxDescriptionLines = Int.MAX_VALUE,
                checked = openInPrivate,
                showSwitchAfter = true,
                modifier = Modifier.settingsCard(index = 0, count = 2),
                onClick = { checked ->
                    fenixSettings.openLinksInAPrivateTab = checked
                    openInPrivate = checked
                },
            )
            // Links that open in private tabs never ask: they go to the private workspace.
            SwitchListItem(
                label = stringResource(R.string.dejavu_external_links_ask),
                description = stringResource(R.string.dejavu_external_links_ask_summary),
                maxLabelLines = Int.MAX_VALUE,
                maxDescriptionLines = Int.MAX_VALUE,
                checked = ask && !openInPrivate,
                enabled = !openInPrivate,
                showSwitchAfter = true,
                modifier = Modifier.settingsCard(index = 1, count = 2),
                onClick = { checked -> settings.setExternalLinkAsk(checked) },
            )
            Column(modifier = Modifier.alpha(if (openInPrivate) DISABLED_ALPHA else 1f)) {
                SettingsHeader(stringResource(R.string.dejavu_external_links_workspace))
                val workspaceRows = workspaces.workspaces.size + 1
                SettingsChoiceRow(
                    label = stringResource(R.string.dejavu_external_links_last_workspace),
                    selected = chosenWorkspace == null,
                    modifier = Modifier.settingsCard(0, workspaceRows),
                    onClick = { settings.setExternalLinkWorkspace(null) },
                )
                workspaces.workspaces.forEachIndexed { index, workspace ->
                    SettingsChoiceRow(
                        label = listOfNotNull(workspaceIconText(workspace.icon), workspace.name).joinToString("  "),
                        selected = workspace.id == chosenWorkspace?.id,
                        modifier = Modifier.settingsCard(index + 1, workspaceRows),
                        onClick = { settings.setExternalLinkWorkspace(workspace.id) },
                    )
                }
                SettingsHeader(stringResource(R.string.dejavu_external_links_container))
                val permanent = records.orEmpty().filterNot { it.showsAsTemporary }
                val containerRows = permanent.size + 3
                SettingsChoiceRow(
                    label = stringResource(R.string.dejavu_external_links_workspace_container),
                    selected = container == null,
                    modifier = Modifier.settingsCard(0, containerRows),
                    onClick = { settings.setExternalLinkContainer(null) },
                )
                SettingsChoiceRow(
                    label = stringResource(R.string.dejavu_workspace_no_container),
                    selected = container == ContainerPick.NoContainer,
                    leading = { NoContainerIcon() },
                    modifier = Modifier.settingsCard(1, containerRows),
                    onClick = { settings.setExternalLinkContainer(ContainerPick.NoContainer) },
                )
                permanent.forEachIndexed { index, record ->
                    val pick = ContainerPick.Container(record.contextId)
                    SettingsChoiceRow(
                        label = record.name,
                        selected = container == pick,
                        leading = { ContainerIcon(record) },
                        modifier = Modifier.settingsCard(index + 2, containerRows),
                        onClick = { settings.setExternalLinkContainer(pick) },
                    )
                }
                SettingsChoiceRow(
                    label = stringResource(R.string.dejavu_new_temporary_container),
                    selected = container == ContainerPick.Temporary,
                    leading = { TemporaryContainerIcon() },
                    modifier = Modifier.settingsCard(containerRows - 1, containerRows),
                    onClick = { settings.setExternalLinkContainer(ContainerPick.Temporary) },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    private companion object {
        const val DISABLED_ALPHA = 0.4f
    }
}

internal fun Fragment.dejavuSettings(): DejavuSettings =
    requireComponents.strictMode.allowViolation(StrictMode::allowThreadDiskReads) {
        DejavuSettings.get(requireContext())
    }

internal fun Fragment.workspaceRepository(): WorkspaceRepository =
    requireComponents.strictMode.allowViolation(StrictMode::allowThreadDiskReads) {
        WorkspaceRepository.get(requireContext())
    }

/** Every keyboard shortcut with its key. Tapping one captures the key combination to give it. */
class DejavuShortcutsFragment : DejavuComposeFragment(R.string.dejavu_settings_shortcuts) {
    @Composable
    override fun DejavuScreen() {
        val settings = remember { dejavuSettings() }
        val context = LocalContext.current
        val saved by settings.shortcuts.collectAsState()
        var editing by remember { mutableStateOf<ShortcutAction?>(null) }
        LaunchedEffect(Unit) { NewThings.seen(context, NewThing.KEYBOARD_SHORTCUTS) }
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                text = stringResource(R.string.dejavu_shortcuts_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            ShortcutAction.entries.forEachIndexed { index, action ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .settingsCard(index, ShortcutAction.entries.size)
                        .fillMaxWidth()
                        .clickable { editing = action }
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                ) {
                    Text(
                        text = stringResource(action.label, action.labelArg),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = KeyboardShortcuts.comboOf(action, saved)?.label()
                            ?: stringResource(R.string.dejavu_shortcuts_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        editing?.let { action ->
            ShortcutDialog(
                action = action,
                saved = saved,
                onSet = { settings.setShortcut(action.key, it) },
                onSwap = { other, combo ->
                    settings.setShortcut(other.key, KeyboardShortcuts.comboOf(action, saved)?.encode() ?: "")
                    settings.setShortcut(action.key, combo.encode())
                },
                onDismiss = { editing = null },
            )
        }
    }
}

/** Keys that move focus, kept inside the shortcut dialog's recording field. */
private val FOCUS_KEYS = setOf(
    KeyEvent.KEYCODE_TAB,
    KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
)

@Composable
private fun ShortcutDialog(
    action: ShortcutAction,
    saved: Map<String, String>,
    onSet: (String?) -> Unit,
    onSwap: (ShortcutAction, KeyCombo) -> Unit,
    onDismiss: () -> Unit,
) {
    var captured by remember { mutableStateOf<KeyCombo?>(null) }
    val current = KeyboardShortcuts.comboOf(action, saved)
    val taken = captured?.let { KeyboardShortcuts.conflictOf(action, it, saved) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    DisposableEffect(Unit) {
        KeyboardShortcuts.recording = true
        onDispose { KeyboardShortcuts.recording = false }
    }
    DejavuDialog(
        title = stringResource(action.label, action.labelArg),
        onDismissRequest = onDismiss,
        buttons = {
            DejavuDialogButton(stringResource(R.string.dejavu_cancel), onDismiss)
            val combo = captured
            if (taken != null && combo != null) {
                DejavuDialogButton(
                    stringResource(R.string.dejavu_shortcuts_swap),
                    { onSwap(taken, combo); onDismiss() },
                    DejavuButtonStyle.Primary,
                )
            } else {
                DejavuDialogButton(
                    stringResource(R.string.dejavu_shortcuts_save),
                    { onSet(combo?.encode()); onDismiss() },
                    DejavuButtonStyle.Primary,
                    enabled = combo != null && combo != current,
                )
            }
        },
    ) {
        Text(
            text = stringResource(
                R.string.dejavu_shortcuts_current,
                current?.label() ?: stringResource(R.string.dejavu_shortcuts_none),
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = captured?.label() ?: stringResource(R.string.dejavu_shortcuts_press),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .padding(vertical = 16.dp)
                .focusRequester(focus)
                .onPreviewKeyEvent {
                    // Lone modifiers and keys without Ctrl or Alt are not shortcuts, so they keep their usual job,
                    // except Tab and arrows, which would move focus off this field and stop the recording.
                    val pressed = KeyCombo.of(it.nativeKeyEvent)?.takeIf { combo -> combo.hasCtrlOrAlt }
                        ?: return@onPreviewKeyEvent it.nativeKeyEvent.keyCode in FOCUS_KEYS
                    if (it.type == KeyEventType.KeyDown) captured = pressed
                    true
                }
                .focusable(),
        )
        val combo = captured
        if (taken != null && combo != null) {
            Text(
                text = stringResource(
                    R.string.dejavu_shortcuts_taken,
                    combo.label(),
                    stringResource(taken.label, taken.labelArg),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (combo?.editsText == true) {
            Text(
                text = stringResource(R.string.dejavu_shortcuts_text_keys, combo.label()),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Row(modifier = Modifier.padding(top = 16.dp)) {
            DejavuDialogButton(
                stringResource(R.string.dejavu_shortcuts_reset),
                { onSet(null); onDismiss() },
                enabled = action.key in saved,
            )
            Spacer(Modifier.width(8.dp))
            DejavuDialogButton(
                stringResource(R.string.dejavu_shortcuts_clear),
                { onSet(""); onDismiss() },
                enabled = current != null,
            )
        }
    }
}
