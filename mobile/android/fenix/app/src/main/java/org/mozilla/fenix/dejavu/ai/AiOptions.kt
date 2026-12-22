/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import org.mozilla.fenix.dejavu.actions.ActionPlace
import org.mozilla.fenix.dejavu.actions.RowAction
import org.mozilla.fenix.dejavu.actions.SwipeDirection
import org.mozilla.fenix.dejavu.actions.swipeChoices
import org.mozilla.fenix.dejavu.browser.BarsLayout
import org.mozilla.fenix.dejavu.browser.LoadingColorsChoice
import org.mozilla.fenix.dejavu.history.HistoryGrouping
import org.mozilla.fenix.dejavu.menu.ActionsBarLayout
import org.mozilla.fenix.dejavu.menu.AddressBarButtons
import org.mozilla.fenix.dejavu.menu.MoreMenuLayout
import org.mozilla.fenix.dejavu.settings.BarButton
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.settings.SidebarLook
import org.mozilla.fenix.dejavu.settings.TabSort
import org.mozilla.fenix.dejavu.ui.AccentColor
import org.mozilla.fenix.dejavu.ui.IconStyle
import org.mozilla.fenix.utils.Settings

internal class AiOption(val current: String, val choices: List<String>, val change: (String) -> Unit)

private val gradient = Regex("#[0-9a-fA-F]{6}(,#[0-9a-fA-F]{6}){0,2}")

internal fun List<Int>.colorCodes() = joinToString(",") {
    "#" + (it and 0xffffff).toString(16).padStart(6, '0')
}.ifEmpty { "none" }

internal fun parseColors(value: String): List<Int> {
    if (value == "none") return emptyList()
    require(gradient.matches(value))
    return value.split(',').map { it.drop(1).toInt(16) or 0xff000000.toInt() }
}

internal fun allowedOption(key: String, value: String, choices: List<String>): Boolean {
    if (key == "loadingCustomColors") return value == "none" || gradient.matches(value)
    if (key == "fullScreenButtonHeight") return value.toFloatOrNull()?.let { it in 0f..1f } == true
    if (!key.startsWith("buttons.")) return value in choices
    val parts = value.split(',')
    return when (key) {
        "buttons.address" -> value == "default" || (parts.size == 2 && parts.all { it == "none" || it in choices })
        "buttons.actions" -> value == "none" || (parts.size <= ActionsBarLayout.MAX_BUTTONS && parts.all { it in choices })
        "buttons.menu" -> {
            if (value == "none") return true
            val rows = value.split('|').map { it.split(',') }
            rows.size <= 32 && rows.flatten().all { it in choices } && MoreMenuLayout.normalized(rows) == rows
        }
        else -> value == "none" || (parts.size <= DejavuSettings.MAX_ROW_ACTIONS &&
            parts.distinct() == parts && parts.all { it in choices })
    }
}

internal fun aiOptions(
    settings: DejavuSettings,
    browser: Settings,
    workspaces: List<String>,
): Map<String, AiOption> = buildMap {
    fun toggle(key: String, current: Boolean, set: (Boolean) -> Unit) {
        put(key, AiOption(current.toString(), listOf("true", "false")) { set(it.toBooleanStrict()) })
    }

    fun <T> choice(key: String, current: T, choices: List<T>, name: (T) -> String, set: (T) -> Unit) {
        val values = choices.associateBy(name)
        if (name(current) in values) {
            put(key, AiOption(name(current), values.keys.toList()) { set(values.getValue(it)) })
        }
    }

    fun size(key: String, value: Int, range: IntRange, set: (Int) -> Unit) =
        choice(key, value, range.toList(), Int::toString, set)

    with(settings) {
        toggle("temporaryContainersByDefault", temporaryContainersByDefault.value, ::setTemporaryContainersByDefault)
        toggle("askAboutExternalLinks", externalLinkAsk.value, ::setExternalLinkAsk)
        toggle("essentialsPerContainer", essentialsPerContainer.value, ::setEssentialsPerContainer)
        toggle("showEssentials", essentialsShown.value, ::setEssentialsShown)
        toggle("showEssentialNames", essentialNames.value, ::setEssentialNames)
        toggle("hideSystemBars", systemBarsHidden.value, ::setSystemBarsHidden)
        toggle("matchPageColor", matchPageColor.value, ::setMatchPageColor)
        toggle("fullScreen", fullScreenView.value, ::setFullScreenView)
        toggle("fullScreenButtonAtEnd", fullScreenButton.value.atEnd) {
            setFullScreenButton(fullScreenButton.value.copy(atEnd = it))
        }
        put("fullScreenButtonHeight", AiOption(fullScreenButton.value.height.toString(), listOf("0.0 to 1.0")) {
            setFullScreenButton(fullScreenButton.value.copy(height = it.toFloat()))
        })
        toggle("animations", animations.value, ::setAnimations)
        toggle("genieEffect", genieEffect.value, ::setGenieEffect)
        toggle("highRefreshRate", highRefreshRate.value, ::setHighRefreshRate)
        toggle("homeSearchAtBottom", homeSearchAtBottom.value, ::setHomeSearchAtBottom)
        toggle("homeMediaPlayer", homeMediaPlayer.value, ::setHomeMediaPlayer)
        toggle("hideMenuEditor", moreMenuEditHidden.value, ::setMoreMenuEditHidden)
        choice("tabSleepMinutes", tabSleepMinutes.value, listOf(0, 10, 20, 60), Int::toString, ::setTabSleepMinutes)
        choice("awakeTabLimit", awakeTabLimit.value, listOf(0, 3, 6, 10, 20), Int::toString, ::setAwakeTabLimit)
        choice("bars", barsLayout.value, BarsLayout.entries, { it.key }, ::setBarsLayout)
        choice("accent", accentColor.value, AccentColor.available(), { it.key }, ::setAccentColor)
        choice("icons", iconStyle.value, IconStyle.entries, { it.key }, ::setIconStyle)
        choice("loadingColors", loadingColors.value, LoadingColorsChoice.entries, { it.key }, ::setLoadingColors)
        val colors = loadingCustomColors.value
        if (colors.size <= 3 && colors.all { it ushr 24 == 255 }) {
            put("loadingCustomColors", AiOption(colors.colorCodes(), listOf("none", "1-3 comma-separated #RRGGBB")) {
                setLoadingCustomColors(parseColors(it))
            })
        }
        choice("historyGrouping", historyGrouping, HistoryGrouping.entries, { it.key }) { historyGrouping = it }
        val look = sidebarLook.value
        fun update(change: SidebarLook.() -> SidebarLook) = setSidebarLook(sidebarLook.value.change())
        toggle("sidebarSiteIcons", look.showSiteIcons) { update { copy(showSiteIcons = it) } }
        toggle("sidebarHeader", look.showWorkspaceHeader) { update { copy(showWorkspaceHeader = it) } }
        toggle("sidebarPageControls", look.showPageControls) { update { copy(showPageControls = it) } }
        toggle("sidebarBottomBar", look.showBottomBar) { update { copy(showBottomBar = it) } }
        toggle("sidebarPinButtons", look.showPinButtons) { update { copy(showPinButtons = it) } }
        size("sidebarRowHeight", look.rowHeight, SidebarLook.ROW_HEIGHTS) { update { copy(rowHeight = it) } }
        size("sidebarSiteIconSize", look.siteIconSize, SidebarLook.SITE_ICON_SIZES) { update { copy(siteIconSize = it) } }
        size("sidebarBarIconSize", look.barIconSize, SidebarLook.BAR_ICON_SIZES) { update { copy(barIconSize = it) } }
        for (button in BarButton.entries) {
            toggle("sidebar.${button.key}", button !in look.hiddenBarButtons) { shown ->
                update { copy(hiddenBarButtons = if (shown) hiddenBarButtons - button else hiddenBarButtons + button) }
            }
        }
        fun buttons(key: String, current: String, allowed: List<String>, set: (String) -> Unit) {
            if (allowedOption(key, current, allowed)) put(key, AiOption(current, allowed, set))
        }
        val barEntries = ActionsBarLayout.available(emptyList()).map { it.key }
        val address = addressBarButtons.value?.let { (it.start ?: "none") + "," + (it.end ?: "none") }
        buttons("buttons.address", address ?: "default", barEntries) { value ->
            if (value == "default") {
                resetAddressBarButtons()
            } else {
                val (start, end) = value.split(',').map { it.takeUnless { key -> key == "none" } }
                setAddressBarButtons(AddressBarButtons(start, end))
            }
        }
        val actions = actionsBarKeys.value.joinToString(",").ifEmpty { "none" }
        buttons("buttons.actions", actions, barEntries) { setActionsBar(if (it == "none") emptyList() else it.split(',')) }
        val menu = moreMenuRows.value.joinToString("|") { it.joinToString(",") }.ifEmpty { "none" }
        buttons("buttons.menu", menu, MoreMenuLayout.available(emptyList()).map { it.key }) { value ->
            setMoreMenuRows(if (value == "none") emptyList() else value.split('|').map { it.split(',') })
        }
        for (place in ActionPlace.entries.filter { it.isRow }) {
            val current = rowKeys(place).value.joinToString(",").ifEmpty { "none" }
            val allowed = RowAction.available(place, emptyList()).map { it.key }
            buttons("buttons." + place.name.lowercase(), current, allowed) { value ->
                rowKeys(place).value.forEach { setRowAction(place, it, false) }
                if (value != "none") value.split(',').forEach { setRowAction(place, it, true) }
            }
        }
        val swipes = listOf("none") + swipeChoices(emptyList()).map { it.key }
        for (direction in SwipeDirection.entries) {
            val current = swipeKey(direction).value ?: "none"
            if (current in swipes) {
                put("swipe.${direction.name.lowercase()}", AiOption(current, swipes) {
                    setSwipeAction(direction, it.takeUnless { key -> key == "none" })
                })
            }
        }
        for (action in RowAction.available(ActionPlace.SELECTION, emptyList())) {
            toggle("selection.${action.key}", action.key !in hiddenSelectionKeys.value) {
                setSelectionAction(action.key, it)
            }
        }
        for (id in workspaces) {
            choice("sort.$id", tabSort(id), TabSort.entries, { it.key }) { setTabSort(id, it) }
            toggle("collapsePins.$id", id in collapsedPins.value) { setPinsCollapsed(id, it) }
        }
    }
    with(browser) {
        toggle("bottomTabStrip", shouldUseBottomTabStrip) { shouldUseBottomTabStrip = it }
        toggle("expandedToolbar", shouldUseExpandedToolbar) { shouldUseExpandedToolbar = it }
        toggle("bottomToolbar", shouldUseBottomToolbar) { shouldUseBottomToolbar = it }
        toggle("dynamicToolbar", isDynamicToolbarEnabled) { isDynamicToolbarEnabled = it }
        toggle("swipeToolbarToSwitchTabs", isSwipeToolbarToSwitchTabsEnabled) { isSwipeToolbarToSwitchTabsEnabled = it }
        toggle("swipeToolbarToShowTabs", isSwipeToolbarToShowTabsEnabled) { isSwipeToolbarToShowTabsEnabled = it }
        toggle("tabGrid", gridTabView) { gridTabView = it }
        toggle("inactiveTabs", inactiveTabsAreEnabled) { inactiveTabsAreEnabled = it }
        toggle("mouseSupport", isMouseSupportEnabled) { isMouseSupportEnabled = it }
        toggle("forceZoom", forceEnableZoom) { forceEnableZoom = it }
        toggle("offerTranslation", offerTranslation) { offerTranslation = it }
        toggle("pictureInPicture", enablePictureInPictureWindow) { enablePictureInPictureWindow = it }
        toggle("voiceSearch", shouldShowVoiceSearch) { shouldShowVoiceSearch = it }
        val opening = mapOf(
            "home" to alwaysOpenTheHomepageWhenOpeningTheApp,
            "lastTab" to alwaysOpenTheLastTabWhenOpeningTheApp,
            "homeAfterFourHours" to openHomepageAfterFourHoursOfInactivity,
        )
        opening.filterValues { it }.keys.singleOrNull()?.let { current ->
            put("startup", AiOption(current, opening.keys.toList()) {
                alwaysOpenTheHomepageWhenOpeningTheApp = it == "home"
                alwaysOpenTheLastTabWhenOpeningTheApp = it == "lastTab"
                openHomepageAfterFourHoursOfInactivity = it == "homeAfterFourHours"
            })
        }
        val theme = mapOf(
            "light" to shouldUseLightTheme, "dark" to shouldUseDarkTheme,
            "oled" to shouldUseOledTheme, "system" to shouldFollowDeviceTheme,
        )
        val selected = theme.filterValues { it }.keys
        if (selected.size <= 1) {
            put("theme", AiOption(selected.singleOrNull() ?: "default", theme.keys.toList() + "default") {
                shouldUseLightTheme = it == "light"
                shouldUseDarkTheme = it == "dark"
                shouldUseOledTheme = it == "oled"
                shouldFollowDeviceTheme = it == "system"
            })
        }
        val closing = mapOf(
            "manual" to manuallyCloseTabs, "day" to closeTabsAfterOneDay,
            "week" to closeTabsAfterOneWeek, "month" to closeTabsAfterOneMonth,
        )
        closing.filterValues { it }.keys.singleOrNull()?.let { current ->
            put("autoCloseTabs", AiOption(current, closing.keys.toList()) {
                manuallyCloseTabs = it == "manual"
                closeTabsAfterOneDay = it == "day"
                closeTabsAfterOneWeek = it == "week"
                closeTabsAfterOneMonth = it == "month"
            })
        }
    }
    toggle("tabSidebar", browser.isVerticalTabsEnabled) { browser.isVerticalTabsEnabled = it }
    toggle("autoHideSidebar", browser.isVerticalTabsAutoHide) { browser.isVerticalTabsAutoHide = it }
    toggle("sidebarHandle", browser.isSidebarHandleShown) { browser.isSidebarHandleShown = it }
    toggle("pullToRefresh", browser.isPullToRefreshEnabledInBrowser) { browser.isPullToRefreshEnabledInBrowser = it }
    toggle("tabStrip", browser.isTabStripEnabled) { browser.isTabStripEnabled = it }
}
