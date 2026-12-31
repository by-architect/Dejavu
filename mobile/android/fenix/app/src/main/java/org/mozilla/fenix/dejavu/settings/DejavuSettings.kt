/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import mozilla.components.lib.dataprotect.SecureAbove22Preferences
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.fenix.dejavu.actions.ActionPlace
import org.mozilla.fenix.dejavu.actions.CustomAction
import org.mozilla.fenix.dejavu.actions.RowAction
import org.mozilla.fenix.dejavu.actions.SwipeActions
import org.mozilla.fenix.dejavu.actions.SwipeDirection
import org.mozilla.fenix.dejavu.actions.TabAction
import org.mozilla.fenix.dejavu.browser.BarsLayout
import org.mozilla.fenix.dejavu.browser.FloatingButtonPlace
import org.mozilla.fenix.dejavu.browser.LoadingColorsChoice
import org.mozilla.fenix.dejavu.containers.ContainerPick
import org.mozilla.fenix.dejavu.discover.NewThing
import org.mozilla.fenix.dejavu.discover.TipsMode
import org.mozilla.fenix.dejavu.history.HistoryGrouping
import org.mozilla.fenix.dejavu.menu.ActionsBarLayout
import org.mozilla.fenix.dejavu.menu.AddressBarButtons
import org.mozilla.fenix.dejavu.menu.MoreMenuLayout
import org.mozilla.fenix.dejavu.ui.AccentColor
import org.mozilla.fenix.dejavu.ui.IconStyle
import org.mozilla.fenix.dejavu.workspaces.WorkspaceLockTime

/**
 * Device local Dejavu preferences: where actions are shown, the custom actions and the menus. They are not synced.
 */
class DejavuSettings private constructor(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Custom actions can hold API tokens in their headers and addresses, so they are encrypted with the Android
    // Keystore. Where the Keystore fails, they stay in the plain preferences rather than being lost.
    private val secrets by lazy { SecureAbove22Preferences(context, SECRETS_NAME) }

    private val _customActions = MutableStateFlow(readCustomActions())
    private val _pinnedRowKeys = MutableStateFlow(readKeys(KEY_PINNED_ROW_ACTIONS, DEFAULT_PINNED_ROW_ACTIONS))
    private val _unpinnedRowKeys = MutableStateFlow(readKeys(KEY_UNPINNED_ROW_ACTIONS, DEFAULT_UNPINNED_ROW_ACTIONS))
    private val _folderRowKeys = MutableStateFlow(readKeys(KEY_FOLDER_ROW_ACTIONS, DEFAULT_FOLDER_ROW_ACTIONS))
    private val _sidebarLook = MutableStateFlow(readSidebarLook())

    /** How the tab list and the bars of the home screen look in the tab sidebar. See [SidebarLook]. */
    val sidebarLook: StateFlow<SidebarLook> = _sidebarLook.asStateFlow()

    fun setSidebarLook(look: SidebarLook) {
        _sidebarLook.value = look
        prefs.edit {
            putInt(KEY_LOOK_ROW_HEIGHT, look.rowHeight)
            putInt(KEY_LOOK_SITE_ICON_SIZE, look.siteIconSize)
            putInt(KEY_LOOK_BAR_ICON_SIZE, look.barIconSize)
            putBoolean(KEY_LOOK_SITE_ICONS, look.showSiteIcons)
            putBoolean(KEY_LOOK_WORKSPACE_HEADER, look.showWorkspaceHeader)
            putBoolean(KEY_LOOK_PAGE_CONTROLS, look.showPageControls)
            putBoolean(KEY_LOOK_BOTTOM_BAR, look.showBottomBar)
            putBoolean(KEY_LOOK_PIN_BUTTONS, look.showPinButtons)
            putString(KEY_LOOK_HIDDEN_BAR_BUTTONS, look.hiddenBarButtons.joinToString(",") { it.key })
        }
    }

    /** Goes back to the look the sidebar starts with. */
    fun resetSidebarLook() {
        _sidebarLook.value = SidebarLook()
        prefs.edit { LOOK_KEYS.forEach { remove(it) } }
    }

    private fun readSidebarLook(): SidebarLook {
        val default = SidebarLook()
        val hidden = prefs.getString(KEY_LOOK_HIDDEN_BAR_BUTTONS, null)?.split(",").orEmpty()
        return SidebarLook(
            rowHeight = prefs.getInt(KEY_LOOK_ROW_HEIGHT, default.rowHeight).coerceIn(SidebarLook.ROW_HEIGHTS),
            siteIconSize = prefs.getInt(KEY_LOOK_SITE_ICON_SIZE, default.siteIconSize)
                .coerceIn(SidebarLook.SITE_ICON_SIZES),
            barIconSize = prefs.getInt(KEY_LOOK_BAR_ICON_SIZE, default.barIconSize).coerceIn(SidebarLook.BAR_ICON_SIZES),
            showSiteIcons = prefs.getBoolean(KEY_LOOK_SITE_ICONS, default.showSiteIcons),
            showWorkspaceHeader = prefs.getBoolean(KEY_LOOK_WORKSPACE_HEADER, default.showWorkspaceHeader),
            showPageControls = prefs.getBoolean(KEY_LOOK_PAGE_CONTROLS, default.showPageControls),
            showBottomBar = prefs.getBoolean(KEY_LOOK_BOTTOM_BAR, default.showBottomBar),
            showPinButtons = prefs.getBoolean(KEY_LOOK_PIN_BUTTONS, default.showPinButtons),
            hiddenBarButtons = BarButton.entries.filter { it.key in hidden }.toSet(),
        )
    }
    private val _essentialsPerContainer = MutableStateFlow(
        prefs.getBoolean(KEY_ESSENTIALS_PER_CONTAINER, prefs.getBoolean(KEY_ESSENTIALS_PER_CONTAINER_SYNCED, false)),
    )
    private val _temporaryContainersByDefault =
        MutableStateFlow(prefs.getBoolean(KEY_TEMPORARY_CONTAINERS_BY_DEFAULT, false))
    private val _externalLinkWorkspaceId = MutableStateFlow(prefs.getString(KEY_EXTERNAL_LINK_WORKSPACE, null))
    private val _externalLinkContainer =
        MutableStateFlow(ContainerPick.fromKey(prefs.getString(KEY_EXTERNAL_LINK_CONTAINER, null)))
    private val _externalLinkAsk = MutableStateFlow(prefs.getBoolean(KEY_EXTERNAL_LINK_ASK, false))
    private val _moreMenuRows = MutableStateFlow(readMoreMenuRows())
    private val _moreMenuEditHidden = MutableStateFlow(prefs.getBoolean(KEY_MORE_MENU_EDIT_HIDDEN, false))
    private val _systemBarsHidden = MutableStateFlow(prefs.getBoolean(KEY_SYSTEM_BARS_HIDDEN, false))
    private val _matchPageColor = MutableStateFlow(prefs.getBoolean(KEY_MATCH_PAGE_COLOR, true))
    private val _fullScreenView = MutableStateFlow(prefs.getBoolean(KEY_FULL_SCREEN_VIEW, false))
    private val _fullScreenButton = MutableStateFlow(
        FloatingButtonPlace(
            atEnd = prefs.getBoolean(KEY_FULL_SCREEN_BUTTON_AT_END, true),
            height = prefs.getFloat(KEY_FULL_SCREEN_BUTTON_HEIGHT, FloatingButtonPlace.DEFAULT_HEIGHT),
        ),
    )
    private val _animations = MutableStateFlow(prefs.getBoolean(KEY_ANIMATIONS, true))
    private val _genieEffect = MutableStateFlow(prefs.getBoolean(KEY_GENIE_EFFECT, true))
    private val _highRefreshRate = MutableStateFlow(prefs.getBoolean(KEY_HIGH_REFRESH_RATE, true))
    private val _accentColor = MutableStateFlow(AccentColor.of(prefs.getString(KEY_ACCENT_COLOR, null)))
    private val _iconStyle = MutableStateFlow(IconStyle.of(prefs.getString(KEY_ICON_STYLE, null)))
    private val _loadingColors =
        MutableStateFlow(LoadingColorsChoice.fromKey(prefs.getString(KEY_LOADING_COLORS, null)))
    private val _loadingCustomColors = MutableStateFlow(readColors(KEY_LOADING_CUSTOM_COLORS))
    private val _barsLayout = MutableStateFlow(BarsLayout.fromKey(prefs.getString(KEY_BARS_LAYOUT, null)))
    private val _homeSearchAtBottom = MutableStateFlow(prefs.getBoolean(KEY_HOME_SEARCH_AT_BOTTOM, false))
    private val _swipeRightKey = MutableStateFlow(prefs.getString(KEY_SWIPE_RIGHT, null))
    private val _swipeLeftKey = MutableStateFlow(prefs.getString(KEY_SWIPE_LEFT, null))
    private val _homeMediaPlayer = MutableStateFlow(prefs.getBoolean(KEY_HOME_MEDIA_PLAYER, true))
    private val _addressBarButtons = MutableStateFlow(readAddressBarButtons())
    private val _actionsBarKeys = MutableStateFlow(readActionsBar())
    private val _shortcuts = MutableStateFlow(readShortcuts())
    private val _tabSleepMinutes = MutableStateFlow(prefs.getInt(KEY_TAB_SLEEP_MINUTES, DEFAULT_TAB_SLEEP_MINUTES))
    private val _awakeTabLimit = MutableStateFlow(prefs.getInt(KEY_AWAKE_TAB_LIMIT, DEFAULT_AWAKE_TAB_LIMIT))
    private val _welcomeSeen = MutableStateFlow(prefs.getBoolean(KEY_WELCOME_SEEN, false))
    private val _hiddenSelectionKeys = MutableStateFlow(
        prefs.getString(KEY_HIDDEN_SELECTION_ACTIONS, null)?.split(",")?.filter { it.isNotBlank() }?.toSet().orEmpty(),
    )
    private val _tipsMode = MutableStateFlow(readTipsMode())
    private val _seenTips = MutableStateFlow(readSet(KEY_SEEN_TIPS))
    private val _seenNewThings = MutableStateFlow(readSet(KEY_SEEN_NEW_THINGS))
    private val _essentialsShown = MutableStateFlow(prefs.getBoolean(KEY_ESSENTIALS_SHOWN, true))
    private val _essentialNames = MutableStateFlow(prefs.getBoolean(KEY_ESSENTIAL_NAMES, false))
    private val _collapsedPins = MutableStateFlow(readSet(KEY_COLLAPSED_PINS))
    private val _hiddenEssentials = MutableStateFlow(readSet(KEY_HIDDEN_ESSENTIALS))
    private val _workspaceLockTime =
        MutableStateFlow(WorkspaceLockTime.fromKey(prefs.getString(KEY_WORKSPACE_LOCK_TIME, null)))

    /** Actions the user defined, in creation order. */
    val customActions: StateFlow<List<CustomAction>> = _customActions.asStateFlow()

    /** Keys of the [RowAction]s shown on pinned tab rows. */
    val pinnedRowKeys: StateFlow<List<String>> = _pinnedRowKeys.asStateFlow()

    /** Keys of the [RowAction]s shown on unpinned tab rows. */
    val unpinnedRowKeys: StateFlow<List<String>> = _unpinnedRowKeys.asStateFlow()

    /** Keys of the [RowAction]s shown on folder rows. */
    val folderRowKeys: StateFlow<List<String>> = _folderRowKeys.asStateFlow()

    /** Whether every container has its own essentials, shown in the workspaces using that container. */
    val essentialsPerContainer: StateFlow<Boolean> = _essentialsPerContainer.asStateFlow()

    /** Whether the home screen shows the essentials on this phone (issue #278). Sync and other devices keep them. */
    val essentialsShown: StateFlow<Boolean> = _essentialsShown.asStateFlow()

    val essentialNames: StateFlow<Boolean> = _essentialNames.asStateFlow()

    /** Workspace ids whose pinned section is folded on this device. */
    val collapsedPins: StateFlow<Set<String>> = _collapsedPins.asStateFlow()

    /** The ids of the essentials hidden on this phone, see [org.mozilla.fenix.dejavu.home.shownEssentials]. */
    val hiddenEssentials: StateFlow<Set<String>> = _hiddenEssentials.asStateFlow()

    /** Whether new tabs of workspaces without a default container open in new temporary containers. */
    val temporaryContainersByDefault: StateFlow<Boolean> = _temporaryContainersByDefault.asStateFlow()

    /** Workspace links from other apps open in, or `null` for the workspace shown last. */
    val externalLinkWorkspaceId: StateFlow<String?> = _externalLinkWorkspaceId.asStateFlow()

    /** Container links from other apps open in, or `null` for the default of their workspace. */
    val externalLinkContainer: StateFlow<ContainerPick?> = _externalLinkContainer.asStateFlow()

    /**
     * Whether each link from another app first asks for the workspace and the container it opens in, starting from
     * [externalLinkWorkspaceId] and [externalLinkContainer].
     */
    val externalLinkAsk: StateFlow<Boolean> = _externalLinkAsk.asStateFlow()

    /** Rows of the browser's "More" menu, as keys of its entries. See [MoreMenuLayout]. */
    val moreMenuRows: StateFlow<List<List<String>>> = _moreMenuRows.asStateFlow()

    internal var amoledDisabledHosts: Set<String>
        get() = prefs.getStringSet(KEY_AMOLED_DISABLED_HOSTS, emptySet()).orEmpty()
        set(hosts) = prefs.edit { putStringSet(KEY_AMOLED_DISABLED_HOSTS, hosts) }

    /** Whether the "More" menu hides its button that opens the menu's settings. */
    val moreMenuEditHidden: StateFlow<Boolean> = _moreMenuEditHidden.asStateFlow()

    /** Whether the status bar and the navigation bar are hidden while a page shows. */
    val systemBarsHidden: StateFlow<Boolean> = _systemBarsHidden.asStateFlow()

    /** Whether the bars around a page take the background color of the website, or keep the workspace colors. */
    val matchPageColor: StateFlow<Boolean> = _matchPageColor.asStateFlow()

    /**
     * Whether pages fill the whole screen, without Dejavu's bars and the system bars, until the floating button over
     * them shows the bars again, see [org.mozilla.fenix.dejavu.browser.installFullScreenView].
     */
    val fullScreenView: StateFlow<Boolean> = _fullScreenView.asStateFlow()

    /** Where the floating button of [fullScreenView] floats, as the user last dragged it. */
    val fullScreenButton: StateFlow<FloatingButtonPlace> = _fullScreenButton.asStateFlow()

    /**
     * Whether Dejavu's screens, menus and buttons move as they open, close and change, see
     * [org.mozilla.fenix.dejavu.ui.DejavuMotion].
     */
    val animations: StateFlow<Boolean> = _animations.asStateFlow()

    /**
     * Whether the pages the buttons of the home screen open pour out of them, see
     * [org.mozilla.fenix.dejavu.home.PageGenie]. Only while [animations] are on.
     */
    val genieEffect: StateFlow<Boolean> = _genieEffect.asStateFlow()

    /**
     * Whether pages scroll at the screen's fastest refresh rate, like 120 Hz, see
     * [org.mozilla.fenix.dejavu.browser.HighRefreshRate].
     */
    val highRefreshRate: StateFlow<Boolean> = _highRefreshRate.asStateFlow()

    /** The accent color picked in Customize, see [AccentColor]. */
    val accentColor: StateFlow<AccentColor> = _accentColor.asStateFlow()

    /** The style of icons picked in Customize, see [IconStyle]. */
    val iconStyle: StateFlow<IconStyle> = _iconStyle.asStateFlow()

    /** The colors that run through the address bar's letters while a page loads. */
    val loadingColors: StateFlow<LoadingColorsChoice> = _loadingColors.asStateFlow()

    /** The user's own colors for [LoadingColorsChoice.CUSTOM], as ARGB; none before they picked any. */
    val loadingCustomColors: StateFlow<List<Int>> = _loadingCustomColors.asStateFlow()

    /** Where the bars show around pages, and so where the "More" menu opens from. */
    val barsLayout: StateFlow<BarsLayout> = _barsLayout.asStateFlow()

    /**
     * Whether the home screen shows its search bar, with the account and settings buttons, at the bottom, and the bar of
     * the workspaces and the downloads, extensions, bookmarks and history buttons at the top, the other way round.
     */
    val homeSearchAtBottom: StateFlow<Boolean> = _homeSearchAtBottom.asStateFlow()

    /** Whether the home screen shows a player for the media a tab plays. */
    val homeMediaPlayer: StateFlow<Boolean> = _homeMediaPlayer.asStateFlow()


    /**
     * The key of the action that swiping the row of a tab on the home screen to the right runs, or `null` while that
     * turns to the next workspace, see [SwipeActions].
     */
    val swipeRightKey: StateFlow<String?> = _swipeRightKey.asStateFlow()

    /** The key of the action that swiping the row of a tab to the left runs, as [swipeRightKey] is to the right. */
    val swipeLeftKey: StateFlow<String?> = _swipeLeftKey.asStateFlow()

    /**
     * The buttons beside the address bar the user chose, which every layout of the bars shows, or `null` before they
     * chose any, while each layout shows the ones of [AddressBarButtons.defaultFor] it, see [addressBarButtonsIn].
     */
    val addressBarButtons: StateFlow<AddressBarButtons?> = _addressBarButtons.asStateFlow()

    /** Buttons of the actions bar below pages, as keys of its entries. See [ActionsBarLayout]. */
    val actionsBarKeys: StateFlow<List<String>> = _actionsBarKeys.asStateFlow()

    /** Keys of the [RowAction]s left out of the selection bar. Every other action, new ones included, is shown. */
    val hiddenSelectionKeys: StateFlow<Set<String>> = _hiddenSelectionKeys.asStateFlow()

    /** Keyboard shortcuts the user changed, by action key. An encoded key combo, or "" when cleared. */
    val shortcuts: StateFlow<Map<String, String>> = _shortcuts.asStateFlow()

    /** Saves [combo] for the action with [actionKey], "" to clear it or `null` to go back to the default. */
    fun setShortcut(actionKey: String, combo: String?) {
        _shortcuts.value = if (combo == null) _shortcuts.value - actionKey else _shortcuts.value + (actionKey to combo)
        prefs.edit { putString(KEY_SHORTCUTS, JSONObject(_shortcuts.value).toString()) }
    }

    private fun readShortcuts(): Map<String, String> {
        val json = runCatching { JSONObject(prefs.getString(KEY_SHORTCUTS, null) ?: "{}") }.getOrNull()
            ?: return emptyMap()
        return json.keys().asSequence().associateWith { json.optString(it) }
    }

    /** Minutes a tab stays awake after it was last looked at, or 0 to never put tabs to sleep. */
    val tabSleepMinutes: StateFlow<Int> = _tabSleepMinutes.asStateFlow()

    fun setTabSleepMinutes(minutes: Int) {
        _tabSleepMinutes.value = minutes
        prefs.edit { putInt(KEY_TAB_SLEEP_MINUTES, minutes) }
    }

    /**
     * The most tabs awake at once, or 0 for no limit: when one more wakes up, the one used longest ago goes to sleep.
     */
    val awakeTabLimit: StateFlow<Int> = _awakeTabLimit.asStateFlow()

    fun setAwakeTabLimit(limit: Int) {
        _awakeTabLimit.value = limit
        prefs.edit { putInt(KEY_AWAKE_TAB_LIMIT, limit) }
    }

    /** When the locked workspaces the user unlocked lock again. */
    val workspaceLockTime: StateFlow<WorkspaceLockTime> = _workspaceLockTime.asStateFlow()

    fun setWorkspaceLockTime(time: WorkspaceLockTime) {
        _workspaceLockTime.value = time
        prefs.edit { putString(KEY_WORKSPACE_LOCK_TIME, time.key) }
    }

    /** Whether the welcome pages were shown, or are not due, as Dejavu was updated from a version that had them. */
    val welcomeSeen: StateFlow<Boolean> = _welcomeSeen.asStateFlow()

    fun setWelcomeSeen(seen: Boolean) {
        _welcomeSeen.value = seen
        prefs.edit { putBoolean(KEY_WELCOME_SEEN, seen) }
    }

    /**
     * How much the tips about gestures nothing on the screen shows, and the orange dots on what updates brought, point
     * out, see [TipsMode].
     */
    val tipsMode: StateFlow<TipsMode> = _tipsMode.asStateFlow()

    /** Keys of the tips the user acknowledged or hid. */
    val seenTips: StateFlow<Set<String>> = _seenTips.asStateFlow()

    /** Keys of the new things the user looked at, see [org.mozilla.fenix.dejavu.discover.NewThing]. */
    val seenNewThings: StateFlow<Set<String>> = _seenNewThings.asStateFlow()

    /** Chooses [mode]; a mode that shows more tips than the last one shows each of them again. */
    fun setTipsMode(mode: TipsMode) {
        val again = mode.showsMoreThan(_tipsMode.value)
        _tipsMode.value = mode
        if (again) _seenTips.value = emptySet()
        prefs.edit {
            putString(KEY_TIPS_MODE, mode.key)
            if (again) remove(KEY_SEEN_TIPS)
        }
    }

    /** Counts the tip with [key] as seen. */
    fun markTipSeen(key: String) = addKeys(_seenTips, KEY_SEEN_TIPS, listOf(key))

    /** Counts the tips with [keys] as seen. */
    fun markTipsSeen(keys: Collection<String>) = addKeys(_seenTips, KEY_SEEN_TIPS, keys)

    /** Remembers that the user looked at the new thing with [key]. */
    fun markNewThingSeen(key: String) = addKeys(_seenNewThings, KEY_SEEN_NEW_THINGS, listOf(key))

    /** The latest chapter already shown, or the version a fresh install started with. */
    val whatsNewSeen: String?
        get() = prefs.getString(KEY_WHATS_NEW_SEEN, null)

    internal fun markWhatsNewSeen() {
        prefs.edit { putString(KEY_WHATS_NEW_SEEN, NewThing.WHATS_NEW.version) }
        markNewThingSeen(NewThing.WHATS_NEW.key)
    }

    /** When Clear data last deleted the data pages leave behind, like cookies, in milliseconds, or 0. */
    var clearedDataAt: Long
        get() = prefs.getLong(KEY_CLEARED_DATA_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_CLEARED_DATA_AT, value) }

    /** How History lists pages. */
    var historyGrouping: HistoryGrouping
        get() = HistoryGrouping.fromKey(prefs.getString(KEY_HISTORY_GROUPING, null))
        set(value) = prefs.edit { putString(KEY_HISTORY_GROUPING, value.key) }

    /** Keys of the buttons of the rows of [place], which must be one of the rows. */
    fun rowKeys(place: ActionPlace): StateFlow<List<String>> = when (place) {
        ActionPlace.PINNED_ROWS -> pinnedRowKeys
        ActionPlace.UNPINNED_ROWS -> unpinnedRowKeys
        else -> folderRowKeys
    }

    /** Enables or disables a button of the rows of [place]. At most [MAX_ROW_ACTIONS] can be enabled. */
    fun setRowAction(place: ActionPlace, key: String, enabled: Boolean) {
        val (flow, prefKey) = when (place) {
            ActionPlace.PINNED_ROWS -> _pinnedRowKeys to KEY_PINNED_ROW_ACTIONS
            ActionPlace.UNPINNED_ROWS -> _unpinnedRowKeys to KEY_UNPINNED_ROW_ACTIONS
            ActionPlace.FOLDER_ROWS -> _folderRowKeys to KEY_FOLDER_ROW_ACTIONS
            else -> return
        }
        val updated = if (enabled) flow.value + key else flow.value - key
        if (updated.distinct().size > MAX_ROW_ACTIONS) return
        flow.value = updated.distinct()
        prefs.edit { putString(prefKey, flow.value.joinToString(",")) }
    }

    fun setTemporaryContainersByDefault(enabled: Boolean) {
        _temporaryContainersByDefault.value = enabled
        prefs.edit { putBoolean(KEY_TEMPORARY_CONTAINERS_BY_DEFAULT, enabled) }
    }

    fun setExternalLinkWorkspace(workspaceId: String?) {
        _externalLinkWorkspaceId.value = workspaceId
        prefs.edit { putString(KEY_EXTERNAL_LINK_WORKSPACE, workspaceId) }
    }

    fun setExternalLinkContainer(pick: ContainerPick?) {
        _externalLinkContainer.value = pick
        prefs.edit { putString(KEY_EXTERNAL_LINK_CONTAINER, pick?.key) }
    }

    fun setExternalLinkAsk(ask: Boolean) {
        _externalLinkAsk.value = ask
        prefs.edit { putBoolean(KEY_EXTERNAL_LINK_ASK, ask) }
    }

    fun setEssentialsPerContainer(enabled: Boolean) {
        _essentialsPerContainer.value = enabled
        prefs.edit { putBoolean(KEY_ESSENTIALS_PER_CONTAINER, enabled) }
    }

    /**
     * Follows what synced essentials show of Zen's container-specific essentials, which Zen does not sync itself. What
     * the user chose in the settings is kept.
     */
    fun setEssentialsPerContainerFromSync(enabled: Boolean) {
        if (prefs.contains(KEY_ESSENTIALS_PER_CONTAINER)) return
        _essentialsPerContainer.value = enabled
        prefs.edit { putBoolean(KEY_ESSENTIALS_PER_CONTAINER_SYNCED, enabled) }
    }

    fun setMoreMenuRows(rows: List<List<String>>) {
        _moreMenuRows.value = MoreMenuLayout.normalized(rows)
        prefs.edit {
            putString(KEY_MORE_MENU_ROWS, MoreMenuLayout.toJson(_moreMenuRows.value))
            putBoolean(KEY_PAGE_SHORTCUTS_ADDED, true)
        }
    }

    private fun readMoreMenuRows(): List<List<String>> {
        val saved = MoreMenuLayout.fromJson(prefs.getString(KEY_MORE_MENU_ROWS, null)) ?: return MoreMenuLayout.DEFAULT
        val rows = MoreMenuLayout.normalized(saved)
        if (prefs.getBoolean(KEY_PAGE_SHORTCUTS_ADDED, false)) return rows
        val missing = MoreMenuLayout.PAGE_SHORTCUTS - rows.flatten().toSet()
        val upgraded = if (missing.isEmpty()) rows else rows + listOf(missing)
        prefs.edit {
            putString(KEY_MORE_MENU_ROWS, MoreMenuLayout.toJson(upgraded))
            putBoolean(KEY_PAGE_SHORTCUTS_ADDED, true)
        }
        return upgraded
    }

    fun setMoreMenuEditHidden(hidden: Boolean) {
        _moreMenuEditHidden.value = hidden
        prefs.edit { putBoolean(KEY_MORE_MENU_EDIT_HIDDEN, hidden) }
    }

    fun setSystemBarsHidden(hidden: Boolean) {
        _systemBarsHidden.value = hidden
        prefs.edit { putBoolean(KEY_SYSTEM_BARS_HIDDEN, hidden) }
    }

    fun setMatchPageColor(match: Boolean) {
        _matchPageColor.value = match
        prefs.edit { putBoolean(KEY_MATCH_PAGE_COLOR, match) }
    }

    fun setFullScreenView(on: Boolean) {
        _fullScreenView.value = on
        prefs.edit { putBoolean(KEY_FULL_SCREEN_VIEW, on) }
    }

    fun setFullScreenButton(place: FloatingButtonPlace) {
        _fullScreenButton.value = place
        prefs.edit {
            putBoolean(KEY_FULL_SCREEN_BUTTON_AT_END, place.atEnd)
            putFloat(KEY_FULL_SCREEN_BUTTON_HEIGHT, place.height)
        }
    }

    fun setAnimations(on: Boolean) {
        _animations.value = on
        prefs.edit { putBoolean(KEY_ANIMATIONS, on) }
    }

    fun setGenieEffect(on: Boolean) {
        _genieEffect.value = on
        prefs.edit { putBoolean(KEY_GENIE_EFFECT, on) }
    }

    fun setHighRefreshRate(on: Boolean) {
        _highRefreshRate.value = on
        prefs.edit { putBoolean(KEY_HIGH_REFRESH_RATE, on) }
    }

    fun setAccentColor(accent: AccentColor) {
        _accentColor.value = accent
        prefs.edit { putString(KEY_ACCENT_COLOR, accent.key) }
    }

    fun setIconStyle(style: IconStyle) {
        _iconStyle.value = style
        prefs.edit { putString(KEY_ICON_STYLE, style.key) }
    }

    fun setLoadingColors(choice: LoadingColorsChoice) {
        _loadingColors.value = choice
        prefs.edit { putString(KEY_LOADING_COLORS, choice.key) }
    }

    fun setLoadingCustomColors(colors: List<Int>) {
        _loadingCustomColors.value = colors
        prefs.edit { putString(KEY_LOADING_CUSTOM_COLORS, colors.joinToString(",")) }
    }

    fun setEssentialsShown(shown: Boolean) {
        _essentialsShown.value = shown
        prefs.edit { putBoolean(KEY_ESSENTIALS_SHOWN, shown) }
    }

    fun setEssentialNames(shown: Boolean) {
        _essentialNames.value = shown
        prefs.edit { putBoolean(KEY_ESSENTIAL_NAMES, shown) }
    }

    fun setPinsCollapsed(workspaceId: String, collapsed: Boolean) {
        val ids = _collapsedPins.value
        val updated = if (collapsed) ids + workspaceId else ids - workspaceId
        if (updated == ids) return
        _collapsedPins.value = updated
        prefs.edit { putString(KEY_COLLAPSED_PINS, updated.joinToString(",")) }
    }

    internal fun tabSort(workspaceId: String): TabSort {
        val key = prefs.getString(KEY_TAB_SORT + workspaceId, null)
        return TabSort.entries.firstOrNull { it.key == key } ?: TabSort.MANUAL
    }

    internal fun setTabSort(workspaceId: String, sort: TabSort) {
        prefs.edit { putString(KEY_TAB_SORT + workspaceId, sort.key) }
    }

    /** Hides the essential [pinId] on this phone, or shows it again. */
    fun setEssentialHidden(pinId: String, hidden: Boolean) {
        val ids = if (hidden) _hiddenEssentials.value + pinId else _hiddenEssentials.value - pinId
        if (ids == _hiddenEssentials.value) return
        _hiddenEssentials.value = ids
        prefs.edit { putString(KEY_HIDDEN_ESSENTIALS, ids.joinToString(",")) }
    }

    fun setBarsLayout(layout: BarsLayout) {
        _barsLayout.value = layout
        prefs.edit { putString(KEY_BARS_LAYOUT, layout.key) }
    }

    fun setHomeSearchAtBottom(atBottom: Boolean) {
        _homeSearchAtBottom.value = atBottom
        prefs.edit { putBoolean(KEY_HOME_SEARCH_AT_BOTTOM, atBottom) }
    }

    /** The key of the action that swiping the row of a tab [direction] runs, see [swipeRightKey]. */
    fun swipeKey(direction: SwipeDirection): StateFlow<String?> = when (direction) {
        SwipeDirection.RIGHT -> swipeRightKey
        SwipeDirection.LEFT -> swipeLeftKey
    }

    /** Sets the action that swiping the row of a tab [direction] runs by its key, `null` to turn workspaces again. */
    fun setSwipeAction(direction: SwipeDirection, key: String?) {
        val (flow, prefKey) = when (direction) {
            SwipeDirection.RIGHT -> _swipeRightKey to KEY_SWIPE_RIGHT
            SwipeDirection.LEFT -> _swipeLeftKey to KEY_SWIPE_LEFT
        }
        flow.value = key
        prefs.edit { putString(prefKey, key) }
    }

    fun setHomeMediaPlayer(shown: Boolean) {
        _homeMediaPlayer.value = shown
        prefs.edit { putBoolean(KEY_HOME_MEDIA_PLAYER, shown) }
    }

    /** The buttons beside the address bar in [layout]: the ones the user chose, or else the ones it starts with. */
    fun addressBarButtonsIn(layout: BarsLayout): AddressBarButtons =
        _addressBarButtons.value ?: AddressBarButtons.defaultFor(layout)

    /** Sets the buttons beside the address bar, which every layout of the bars shows from then on. */
    fun setAddressBarButtons(buttons: AddressBarButtons) {
        _addressBarButtons.value = buttons
        prefs.edit {
            putString(KEY_ADDRESS_BAR_START, buttons.start.orEmpty())
            putString(KEY_ADDRESS_BAR_END, buttons.end.orEmpty())
        }
    }

    /** Lets every layout of the bars show the buttons beside the address bar it starts with again. */
    fun resetAddressBarButtons() {
        _addressBarButtons.value = null
        prefs.edit {
            remove(KEY_ADDRESS_BAR_START)
            remove(KEY_ADDRESS_BAR_END)
        }
    }

    fun resetMoreMenu() {
        _moreMenuRows.value = MoreMenuLayout.DEFAULT
        prefs.edit { remove(KEY_MORE_MENU_ROWS) }
    }

    /** Adds the entry with [key] to the end of the menu's last row, or of a new row when that one is full. */
    fun addToMoreMenu(key: String) {
        val rows = _moreMenuRows.value
        if (rows.any { key in it }) return
        val last = rows.lastOrNull()
        val fits = last != null && last.size < MoreMenuLayout.MAX_PER_ROW && last.none(MoreMenuLayout::isFullRow) &&
            !MoreMenuLayout.isFullRow(key)
        setMoreMenuRows(if (fits) rows.dropLast(1) + listOf(last.orEmpty() + key) else rows + listOf(listOf(key)))
    }

    /** Takes the entry with [key] out of the menu, every time it is there. */
    fun removeFromMoreMenu(key: String) =
        setMoreMenuRows(_moreMenuRows.value.map { row -> row.filterNot { it == key } })

    /** Sets the buttons of the actions bar, up to [ActionsBarLayout.MAX_BUTTONS], a button maybe more than once. */
    fun setActionsBar(keys: List<String>) {
        _actionsBarKeys.value = keys.take(ActionsBarLayout.MAX_BUTTONS)
        prefs.edit { putString(KEY_ACTIONS_BAR, _actionsBarKeys.value.joinToString(",")) }
    }

    /** Adds the entry with [key] to the end of the actions bar, if it has room. */
    fun addToActionsBar(key: String) {
        val keys = _actionsBarKeys.value
        if (key !in keys && keys.size < ActionsBarLayout.MAX_BUTTONS) setActionsBar(keys + key)
    }

    /** Takes the entry with [key] out of the actions bar, every time it is there. */
    fun removeFromActionsBar(key: String) = setActionsBar(_actionsBarKeys.value.filterNot { it == key })

    fun resetActionsBar() = setActionsBar(ActionsBarLayout.DEFAULT)

    /** Shows or hides an action of the selection bar. */
    fun setSelectionAction(key: String, enabled: Boolean) {
        _hiddenSelectionKeys.value = if (enabled) _hiddenSelectionKeys.value - key else _hiddenSelectionKeys.value + key
        prefs.edit { putString(KEY_HIDDEN_SELECTION_ACTIONS, _hiddenSelectionKeys.value.joinToString(",")) }
    }

    /** Adds [action], or replaces the custom action with the same id. */
    fun saveCustomAction(action: CustomAction) {
        val current = _customActions.value
        _customActions.value = if (current.any { it.id == action.id }) {
            current.map { if (it.id == action.id) action else it }
        } else {
            current + action
        }
        writeCustomActions()
    }

    /** Deletes a custom action and forgets where it was shown. */
    fun deleteCustomAction(id: String) {
        _customActions.value = _customActions.value.filterNot { it.id == id }
        writeCustomActions()
        val key = RowAction.keyOf(id)
        listOf(ActionPlace.PINNED_ROWS, ActionPlace.UNPINNED_ROWS, ActionPlace.FOLDER_ROWS).forEach { place ->
            setRowAction(place, key = key, enabled = false)
        }
        setSelectionAction(key, enabled = true)
        removeFromMoreMenu(key)
        removeFromActionsBar(key)
        SwipeDirection.entries.filter { swipeKey(it).value == key }.forEach { setSwipeAction(it, null) }
        _addressBarButtons.value?.let { buttons ->
            val kept = AddressBarButtons(buttons.start.takeUnless { it == key }, buttons.end.takeUnless { it == key })
            if (kept != buttons) setAddressBarButtons(kept)
        }
    }

    /** Replaces every custom action with [actions], like restoring a backup does. */
    fun replaceCustomActions(actions: List<CustomAction>): Boolean {
        val json = actions.takeIf { it.isNotEmpty() }?.let { JSONArray(it.map(CustomAction::toJson)).toString() }
        val encrypted = runCatching { secrets.putStringAndCommit(KEY_CUSTOM_ACTIONS, json) }
        if (encrypted.getOrNull() == false) return false
        val fallback = if (encrypted.isFailure) {
            if (json == null || !secrets.putStringAndCommit(KEY_CUSTOM_ACTIONS, null)) return false
            json
        } else {
            null
        }
        val saved = prefs.edit().putString(KEY_CUSTOM_ACTIONS, fallback).commit()
        if (saved) _customActions.value = actions
        return saved
    }

    private fun readKeys(key: String, default: List<TabAction>): List<String> =
        prefs.getString(key, null)?.split(",")?.filter { it.isNotBlank() } ?: default.map { it.key }

    private fun readColors(key: String): List<Int> =
        prefs.getString(key, null)?.split(",")?.mapNotNull { it.toIntOrNull() }.orEmpty()

    private fun readSet(key: String): Set<String> =
        prefs.getString(key, null)?.split(",")?.filter { it.isNotBlank() }?.toSet().orEmpty()

    private fun addKeys(flow: MutableStateFlow<Set<String>>, prefKey: String, keys: Collection<String>) {
        if (flow.value.containsAll(keys)) return
        flow.value += keys
        prefs.edit { putString(prefKey, flow.value.joinToString(",")) }
    }

    /**
     * The mode of the tips the user chose. Before there were modes, the tips could only be turned on or off; off hid
     * them the way Hide tips does now, so the tips there were then count as seen, and only updates bring new ones.
     */
    private fun readTipsMode(): TipsMode {
        TipsMode.fromKey(prefs.getString(KEY_TIPS_MODE, null))?.let { return it }
        val mode = if (prefs.getBoolean(KEY_TIPS_ENABLED, true)) TipsMode.ALL else TipsMode.NEW_FEATURES
        prefs.edit {
            putString(KEY_TIPS_MODE, mode.key)
            remove(KEY_TIPS_ENABLED)
            if (mode == TipsMode.NEW_FEATURES) {
                putString(KEY_SEEN_TIPS, (readSet(KEY_SEEN_TIPS) + TIPS_OF_THE_SWITCH).joinToString(","))
            }
        }
        return mode
    }

    private fun readAddressBarButtons(): AddressBarButtons? {
        if (!prefs.contains(KEY_ADDRESS_BAR_START) && !prefs.contains(KEY_ADDRESS_BAR_END)) return null
        return AddressBarButtons(
            start = prefs.getString(KEY_ADDRESS_BAR_START, null)?.takeIf { it.isNotBlank() },
            end = prefs.getString(KEY_ADDRESS_BAR_END, null)?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * The saved actions bar. Before it could be changed on its own, the bar showed the first row of the menu, so that
     * is what it starts as, saved right away so that later changes to the menu leave it alone. A bar still as an older
     * Dejavu started it becomes today's, see [ActionsBarLayout.upgraded].
     */
    private fun readActionsBar(): List<String> {
        prefs.getString(KEY_ACTIONS_BAR, null)?.let { saved ->
            val keys = saved.split(",").filter { it.isNotBlank() }
            val upgraded = ActionsBarLayout.upgraded(keys)
            if (upgraded != keys) prefs.edit { putString(KEY_ACTIONS_BAR, upgraded.joinToString(",")) }
            return upgraded
        }
        val initial = ActionsBarLayout.fromMenu(_moreMenuRows.value)
        prefs.edit { putString(KEY_ACTIONS_BAR, initial.joinToString(",")) }
        return initial
    }

    /** The saved custom actions. Ones an older Dejavu saved in plain text move to the encrypted storage. */
    private fun readCustomActions(): List<CustomAction> {
        val saved = runCatching { secrets.getString(KEY_CUSTOM_ACTIONS) }.getOrNull()
            ?: prefs.getString(KEY_CUSTOM_ACTIONS, null)?.also { saveCustomActions(it) }
        val array = saved?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until array.length()).mapNotNull { CustomAction.fromJson(array.getJSONObject(it)) }
    }

    private fun writeCustomActions() =
        saveCustomActions(JSONArray().apply { _customActions.value.forEach { put(it.toJson()) } }.toString())

    private fun saveCustomActions(json: String) {
        if (runCatching { secrets.putString(KEY_CUSTOM_ACTIONS, json) }.isSuccess) {
            prefs.edit { remove(KEY_CUSTOM_ACTIONS) }
        } else {
            // An older encrypted copy would hide this one when they are read.
            runCatching { secrets.remove(KEY_CUSTOM_ACTIONS) }
            prefs.edit { putString(KEY_CUSTOM_ACTIONS, json) }
        }
    }

    companion object {
        private const val KEY_LOOK_ROW_HEIGHT = "look_row_height"
        private const val KEY_LOOK_SITE_ICON_SIZE = "look_site_icon_size"
        private const val KEY_LOOK_BAR_ICON_SIZE = "look_bar_icon_size"
        private const val KEY_LOOK_SITE_ICONS = "look_site_icons"
        private const val KEY_LOOK_WORKSPACE_HEADER = "look_workspace_header"
        private const val KEY_LOOK_PAGE_CONTROLS = "look_page_controls"
        private const val KEY_LOOK_BOTTOM_BAR = "look_bottom_bar"
        private const val KEY_LOOK_HIDDEN_BAR_BUTTONS = "look_hidden_bar_buttons"
        private const val KEY_LOOK_PIN_BUTTONS = "look_pin_buttons"
        private val LOOK_KEYS = listOf(
            KEY_LOOK_ROW_HEIGHT,
            KEY_LOOK_SITE_ICON_SIZE,
            KEY_LOOK_BAR_ICON_SIZE,
            KEY_LOOK_SITE_ICONS,
            KEY_LOOK_WORKSPACE_HEADER,
            KEY_LOOK_PAGE_CONTROLS,
            KEY_LOOK_BOTTOM_BAR,
            KEY_LOOK_HIDDEN_BAR_BUTTONS,
            KEY_LOOK_PIN_BUTTONS,
        )

        /** The most buttons a tab row can show next to its title. */
        const val MAX_ROW_ACTIONS = 3

        /** How long a tab stays awake by default after it was last looked at. */
        const val DEFAULT_TAB_SLEEP_MINUTES = 20

        /**
         * How many tabs stay awake at once by default. On a 4 GB phone each awake tab took about 65 MB, so six keep
         * Dejavu near 900 MB with more than 1 GB left for the keyboard and other apps, while 40 took 2.8 GB (#240).
         */
        const val DEFAULT_AWAKE_TAB_LIMIT = 6

        // Kept from before the rename to Dejavu, so saved data still loads.
        private const val PREFS_NAME = "kaizen_settings"
        private const val SECRETS_NAME = "dejavu_secrets"
        private const val KEY_PINNED_ROW_ACTIONS = "pinned_row_actions"
        private const val KEY_UNPINNED_ROW_ACTIONS = "unpinned_row_actions"
        private const val KEY_FOLDER_ROW_ACTIONS = "folder_row_actions"
        private const val KEY_CUSTOM_ACTIONS = "custom_actions"
        private const val KEY_HIDDEN_SELECTION_ACTIONS = "hidden_selection_actions"
        private const val KEY_ESSENTIALS_PER_CONTAINER = "essentials_per_container"
        private const val KEY_ESSENTIALS_PER_CONTAINER_SYNCED = "essentials_per_container_synced"
        private const val KEY_TEMPORARY_CONTAINERS_BY_DEFAULT = "temporary_containers_by_default"
        private const val KEY_EXTERNAL_LINK_WORKSPACE = "external_link_workspace"
        private const val KEY_EXTERNAL_LINK_CONTAINER = "external_link_container"
        private const val KEY_EXTERNAL_LINK_ASK = "external_link_ask"
        private const val KEY_MORE_MENU_ROWS = "more_menu_rows"
        private const val KEY_PAGE_SHORTCUTS_ADDED = "page_shortcuts_added"
        private const val KEY_AMOLED_DISABLED_HOSTS = "amoled_disabled_hosts"
        private const val KEY_MORE_MENU_EDIT_HIDDEN = "more_menu_edit_hidden"
        private const val KEY_SYSTEM_BARS_HIDDEN = "system_bars_hidden"
        private const val KEY_MATCH_PAGE_COLOR = "match_page_color"
        private const val KEY_FULL_SCREEN_VIEW = "full_screen_view"
        private const val KEY_FULL_SCREEN_BUTTON_AT_END = "full_screen_button_at_end"
        private const val KEY_FULL_SCREEN_BUTTON_HEIGHT = "full_screen_button_height"
        private const val KEY_ANIMATIONS = "animations"
        private const val KEY_GENIE_EFFECT = "genie_effect"
        private const val KEY_HIGH_REFRESH_RATE = "high_refresh_rate"
        private const val KEY_ACCENT_COLOR = "accent_color"
        private const val KEY_ICON_STYLE = "icon_style"
        private const val KEY_LOADING_COLORS = "loading_colors"
        private const val KEY_LOADING_CUSTOM_COLORS = "loading_custom_colors"
        private const val KEY_ESSENTIALS_SHOWN = "essentials_shown"
        private const val KEY_ESSENTIAL_NAMES = "essential_names"
        private const val KEY_COLLAPSED_PINS = "collapsed_pins"
        private const val KEY_TAB_SORT = "tab_sort_"
        private const val KEY_HIDDEN_ESSENTIALS = "hidden_essentials"
        private const val KEY_BARS_LAYOUT = "bars_layout"
        private const val KEY_HOME_SEARCH_AT_BOTTOM = "home_search_at_bottom"
        private const val KEY_SWIPE_RIGHT = "swipe_right_action"
        private const val KEY_SWIPE_LEFT = "swipe_left_action"
        private const val KEY_HOME_MEDIA_PLAYER = "home_media_player"
        private const val KEY_ADDRESS_BAR_START = "address_bar_start"
        private const val KEY_ADDRESS_BAR_END = "address_bar_end"
        private const val KEY_ACTIONS_BAR = "actions_bar"
        private const val KEY_HISTORY_GROUPING = "history_grouping"
        private const val KEY_SHORTCUTS = "keyboard_shortcuts"
        private const val KEY_TAB_SLEEP_MINUTES = "tab_sleep_minutes"
        private const val KEY_AWAKE_TAB_LIMIT = "awake_tab_limit"
        private const val KEY_WELCOME_SEEN = "welcome_seen"
        private const val KEY_CLEARED_DATA_AT = "cleared_data_at"
        internal const val KEY_WHATS_NEW_SEEN = "whats_new_seen"
        private const val KEY_TIPS_ENABLED = "tips_enabled"
        private const val KEY_TIPS_MODE = "tips_mode"
        private const val KEY_SEEN_TIPS = "seen_tips"

        // The keys of the tips of Dejavu 3.0 to 4.1, while the tips could only be turned on or off.
        private val TIPS_OF_THE_SWITCH = listOf(
            "workspace_name",
            "new_tab",
            "pin",
            "folder",
            "clear",
            "essential_add",
            "essential_hold",
            "workspaces",
            "split",
            "page_menu",
        )
        private const val KEY_SEEN_NEW_THINGS = "seen_new_things"
        private const val KEY_WORKSPACE_LOCK_TIME = "workspace_lock_time"
        private val DEFAULT_PINNED_ROW_ACTIONS = listOf(TabAction.CLOSE)
        private val DEFAULT_UNPINNED_ROW_ACTIONS = listOf(TabAction.PIN, TabAction.CLOSE)
        private val DEFAULT_FOLDER_ROW_ACTIONS = listOf(TabAction.SLEEP)

        @Volatile
        private var instance: DejavuSettings? = null

        /** Returns the process wide [DejavuSettings]. Reads from disk on first use. */
        fun get(context: Context): DejavuSettings =
            instance ?: synchronized(this) {
                instance ?: DejavuSettings(context.applicationContext).also { instance = it }
            }

        /** Returns the settings if they have already been read, without touching the disk. */
        fun peek(): DejavuSettings? = instance
    }
}

/** The buttons chosen with [keys] for the rows of [place], in display order. */
fun resolveRowActions(keys: List<String>, place: ActionPlace, customActions: List<CustomAction>): List<RowAction> =
    RowAction.available(place, customActions).filter { it.key in keys }.take(DejavuSettings.MAX_ROW_ACTIONS)

/** The actions of the selection bar in display order, without the ones hidden with [hiddenKeys]. */
fun resolveSelectionActions(hiddenKeys: Set<String>, customActions: List<CustomAction>): List<RowAction> =
    RowAction.available(ActionPlace.SELECTION, customActions).filter { it.key !in hiddenKeys }

internal enum class TabSort(val key: String) {
    LAST_OPENED("last_opened"),
    LAST_USED("last_used"),
    MANUAL("manual"),
}

/** A button of the home screen's bottom bar that the sidebar can leave out, see [SidebarLook.hiddenBarButtons]. */
enum class BarButton(val key: String) {
    DOWNLOADS("downloads"),
    EXTENSIONS("extensions"),
    BOOKMARKS("bookmarks"),
    HISTORY("history"),
}

/**
 * How the home screen looks in the tab sidebar. The sizes are in dp. The defaults are the home screen's own look, so a
 * sidebar nobody changed looks like it.
 */
data class SidebarLook(
    val rowHeight: Int = 52,
    val siteIconSize: Int = 20,
    val barIconSize: Int = 24,
    val showSiteIcons: Boolean = true,
    val showWorkspaceHeader: Boolean = true,
    val showPageControls: Boolean = true,
    val showBottomBar: Boolean = true,
    val hiddenBarButtons: Set<BarButton> = emptySet(),
    // The pin and unpin buttons of the tab rows; tabs can still be dragged between the pinned and the other tabs.
    val showPinButtons: Boolean = true,
) {
    /** This look with every part shown, for the docked full screen home, which only takes the sizes. */
    fun sizesOnly(): SidebarLook = SidebarLook(rowHeight = rowHeight, siteIconSize = siteIconSize, barIconSize = barIconSize)

    companion object {
        val ROW_HEIGHTS = 36..64
        val SITE_ICON_SIZES = 16..28
        val BAR_ICON_SIZES = 18..32
    }
}
