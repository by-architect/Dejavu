/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.browser.tabstrip

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.core.text.BidiFormatter
import kotlinx.coroutines.flow.map
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.compose.base.modifier.thenConditional
import mozilla.components.compose.base.theme.PreviewThemeProvider
import mozilla.components.compose.base.theme.Theme
import mozilla.components.compose.base.theme.ThemedValue
import mozilla.components.compose.base.theme.ThemedValueProvider
import mozilla.components.concept.engine.utils.ABOUT_HOME_URL
import mozilla.components.feature.tabs.TabsUseCases
import mozilla.components.support.utils.KeyboardState
import mozilla.components.support.utils.keyboardAsState
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.GleanMetrics.TabStrip as TabStripMetrics
import org.mozilla.fenix.R
import org.mozilla.fenix.components.AppStore
import org.mozilla.fenix.components.components
import org.mozilla.fenix.compose.Favicon
import org.mozilla.fenix.compose.ext.isItemPartiallyVisible
import org.mozilla.fenix.dejavu.browser.DejavuTabStrip
import org.mozilla.fenix.dejavu.browser.SLEEPING_TAB_ALPHA
import org.mozilla.fenix.dejavu.browser.closeOnMiddleClick
import org.mozilla.fenix.dejavu.browser.shownPopupTheme
import org.mozilla.fenix.dejavu.discover.Tip
import org.mozilla.fenix.dejavu.discover.TipGesture
import org.mozilla.fenix.dejavu.discover.Tips
import org.mozilla.fenix.dejavu.discover.tipTarget
import org.mozilla.fenix.dejavu.home.SiteIcon
import org.mozilla.fenix.dejavu.ui.DejavuDropdownMenu
import org.mozilla.fenix.dejavu.ui.LocalPopupTheme
import org.mozilla.fenix.tabstray.browser.compose.ReorderableDragItemContainer
import org.mozilla.fenix.tabstray.browser.compose.createListReorderState
import org.mozilla.fenix.tabstray.browser.compose.detectListPressAndDrag
import org.mozilla.fenix.theme.FirefoxTheme

private const val TAB_STRIP_VISIBILITY_ANIMATION_MS = 150

private val minTabStripItemWidth = 130.dp
private val maxTabStripItemWidth = 280.dp
private val tabItemHeight = 40.dp
private val spaceBetweenTabs = 6.dp

// Dejavu: the tabs start, and the add tab button ends, as far from the screen's edges as the address bar's field.
private val tabStripListContentStartPadding = 16.dp
private val tabStripEndPadding = 16.dp
private val titleFadeWidth = 16.dp
private val scrollFadeWidth = 24.dp
private val selectedTabBorderWidth = 2.dp
private val containerMarkWidth = 4.dp
private val containerMarkHeight = 16.dp
private val closeButtonSize = 36.dp
private val closeIconSize = 18.dp

private val tabStripIconSize
    @Composable get() = FirefoxTheme.layout.size.static200

/**
 * Top level composable for the tabs strip.
 *
 * @param isSelectDisabled Whether or not the tabs can be shown as selected.
 * @param showTabCounterButton Show the tab counter button in the tabs strip when true.
 * @param tabStripColors The colors to use for the tabs strip.
 * @param browserStore The [BrowserStore] instance used to observe tabs state.
 * @param appStore The [AppStore] instance used to observe browsing mode.
 * @param tabsUseCases The [TabsUseCases] instance to perform tab actions.
 * @param hideWhenKeyboardShown Whether or not to hide the tabs strip when the keyboard is shown.
 * @param onAddTabClick Invoked when the add tab button is clicked.
 * @param onCloseTabClick Invoked when a tab other than the last remaining open tab is closed.
 * @param onLastTabClose Invoked when the last remaining open tab is closed.
 * @param onSelectedTabClick Invoked when a tab is selected.
 * @param onTabCounterClick Invoked when tab counter is clicked.
 * @param addTabMenu Dejavu: the items of the menu that holding the add tab button opens, given what closes the menu;
 *   holding it does nothing without them.
 */
@Composable
fun TabStrip(
    isSelectDisabled: Boolean = false,
    showTabCounterButton: Boolean = true,
    tabStripColors: TabStripColors = TabStripColors.default(),
    browserStore: BrowserStore = components.core.store,
    appStore: AppStore = components.appStore,
    tabsUseCases: TabsUseCases = components.useCases.tabsUseCases,
    hideWhenKeyboardShown: Boolean,
    onAddTabClick: () -> Unit,
    onCloseTabClick: (isPrivate: Boolean) -> Unit,
    onLastTabClose: (isPrivate: Boolean) -> Unit,
    onSelectedTabClick: (url: String) -> Unit,
    onTabCounterClick: () -> Unit,
    addTabMenu: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
) {
    val isPossiblyPrivateMode by remember {
        appStore.stateFlow.map { it.mode.isPrivate }
    }
        .collectAsState(initial = false)
    val context = LocalContext.current
    val state by remember {
        // Dejavu: the tabs of the place the shown tab is in, see siblingTabs, marked with their containers' colors.
        DejavuTabStrip.shown(context, browserStore.stateFlow).map { (browser, siblings, containerColors) ->
            browser.toTabStripState(
                isSelectDisabled = isSelectDisabled,
                isPossiblyPrivateMode = isPossiblyPrivateMode,
                addTab = onAddTabClick,
                closeTab = { isPrivate, numberOfTabs ->
                    browser.selectedTabId?.let { selectedTabId ->
                        closeTab(
                            numberOfTabs = numberOfTabs,
                            isPrivate = isPrivate,
                            tabsUseCases = tabsUseCases,
                            tabId = selectedTabId,
                            onLastTabClose = onLastTabClose,
                            onCloseTabClick = onCloseTabClick,
                        )
                    }
                },
                siblings = siblings,
                containerColors = containerColors,
            )
        }
    }
        .collectAsState(initial = TabStripState.initial)

    val isKeyboardVisible =
        if (hideWhenKeyboardShown) {
            val keyboardState by keyboardAsState()
            keyboardState == KeyboardState.Opened
        } else {
            false
        }

    AnimatedVisibility(
        visible = !isKeyboardVisible,
        enter =
            expandVertically(
                expandFrom = Alignment.Bottom,
                animationSpec = tween(durationMillis = TAB_STRIP_VISIBILITY_ANIMATION_MS),
            ),
        exit =
            shrinkVertically(
                shrinkTowards = Alignment.Bottom,
                animationSpec = tween(durationMillis = TAB_STRIP_VISIBILITY_ANIMATION_MS),
            ),
    ) {
        TabStripContent(
            state = state,
            showTabCounterButton = showTabCounterButton,
            colors = tabStripColors,
            onAddTabClick = createAddTabClickHandler(onAddTabClick),
            onCloseTabClick =
                createCloseTabClickHandler(
                    numberOfTabs = state.tabs.size,
                    tabsUseCases = tabsUseCases,
                    onLastTabClose = onLastTabClose,
                    onCloseTabClick = onCloseTabClick,
                ),
            onSelectedTabClick = createSelectedTabClickHandler(tabsUseCases, onSelectedTabClick) { tabId ->
                DejavuTabStrip.openClosed(context, tabId)
            },
            onMove = createMoveTabHandler(tabsUseCases) { tabId, targetId, placeAfter ->
                DejavuTabStrip.movePinned(context, tabId, targetId, placeAfter)
            },
            onTabCounterClick = onTabCounterClick,
            addTabMenu = addTabMenu,
        )
    }
}

private fun createAddTabClickHandler(onAddTabClick: () -> Unit): () -> Unit = {
    onAddTabClick()
    TabStripMetrics.newTabTapped.record()
}

private fun createCloseTabClickHandler(
    numberOfTabs: Int,
    tabsUseCases: TabsUseCases,
    onCloseTabClick: (isPrivate: Boolean) -> Unit,
    onLastTabClose: (isPrivate: Boolean) -> Unit,
): (tabId: String, isPrivate: Boolean) -> Unit = { tabId, isPrivate ->
    closeTab(
        numberOfTabs = numberOfTabs,
        isPrivate = isPrivate,
        tabsUseCases = tabsUseCases,
        tabId = tabId,
        onLastTabClose = onLastTabClose,
        onCloseTabClick = onCloseTabClick,
    )
}

// Dejavu: [openClosed] opens a pinned tab whose tab is closed, and tells whether the tab was one.
private fun createSelectedTabClickHandler(
    tabsUseCases: TabsUseCases,
    onSelectedTabClick: (url: String) -> Unit,
    openClosed: (tabId: String) -> Boolean = { false },
): (tabId: String, url: String) -> Unit = { tabId, url ->
    if (!openClosed(tabId)) tabsUseCases.selectTab(tabId)
    onSelectedTabClick(url)
    TabStripMetrics.selectTab.record()
}

// Dejavu: [movePinned] moves a pinned tab or essential among its pins, and tells whether the tab was one.
private fun createMoveTabHandler(
    tabsUseCases: TabsUseCases,
    movePinned: (tabId: String, targetId: String, placeAfter: Boolean) -> Boolean = { _, _, _ -> false },
): (tabId: String, targetId: String, placeAfter: Boolean) -> Unit = { tabId, targetId, placeAfter ->
    if (tabId != targetId && !movePinned(tabId, targetId, placeAfter)) {
        tabsUseCases.moveTabs(listOf(tabId), targetId, placeAfter)
    }
}

@Composable
private fun TabStripContent(
    state: TabStripState,
    colors: TabStripColors,
    showTabCounterButton: Boolean = true,
    onAddTabClick: () -> Unit,
    onCloseTabClick: (id: String, isPrivate: Boolean) -> Unit,
    onSelectedTabClick: (tabId: String, url: String) -> Unit,
    onMove: (tabId: String, targetId: String, placeAfter: Boolean) -> Unit,
    onTabCounterClick: () -> Unit,
    addTabMenu: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(dimensionResource(R.dimen.tab_strip_height))
                .background(brush = colors.backgroundBrush)
                .systemGestureExclusion(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TabsList(
                state = state,
                modifier = Modifier.weight(1f, fill = false),
                colors = colors,
                onCloseTabClick = onCloseTabClick,
                onSelectedTabClick = onSelectedTabClick,
                onMove = onMove,
            )

            AddTabButton(colors = colors, onClick = onAddTabClick, menu = addTabMenu)
            Spacer(modifier = Modifier.width(tabStripEndPadding))
        }

        if (showTabCounterButton) {
            TabStripTabCounterButton(
                tabCount = state.tabs.size,
                size = dimensionResource(R.dimen.tab_strip_height),
                menuItems = state.menuItems,
                privacyBadgeVisible = state.isPrivateMode,
                onClick = onTabCounterClick,
            )
        }
    }
}

// There is a bug with `BoxWithConstraints` where it flags the `BoxWithConstraintsScope` being unused
// even though it's being used implicitly below via the `maxWidth` property of `BoxWithConstraintsScope`.
@Composable
private fun TabsList(
    state: TabStripState,
    colors: TabStripColors,
    modifier: Modifier = Modifier,
    onCloseTabClick: (id: String, isPrivate: Boolean) -> Unit,
    onSelectedTabClick: (tabId: String, url: String) -> Unit,
    onMove: (tabId: String, targetId: String, placeAfter: Boolean) -> Unit,
) {
    BoxWithConstraints(modifier = modifier) {
        val listState = rememberLazyListState()
        val tabWidth = calculateTabWidth(state.tabs.size)

        val reorderState =
            createListReorderState(
                listState = listState,
                onMove = { movedTab, adjacentTab ->
                    onMove(
                        (movedTab.key as String),
                        (adjacentTab.key as String),
                        movedTab.index < adjacentTab.index,
                    )
                },
                ignoredItems = emptyList(),
            )

        LazyRow(
            modifier =
                Modifier.detectListPressAndDrag(
                        reorderState = reorderState,
                        listState = listState,
                        shouldLongPressToDrag = true,
                    )
                    .scrollFade(listState)
                    .selectableGroup(),
            state = listState,
            contentPadding = PaddingValues(start = tabStripListContentStartPadding),
        ) {
            itemsIndexed(
                items = state.tabs,
                key = { _, item -> item.id },
            ) { index, itemState ->
                // Dejavu: a closed tab, or every tab of the place the bar showed before, goes at once. Fading out,
                // such tabs could stay drawn under the bar's tabs, where taps went through them to the tabs below.
                ReorderableDragItemContainer(
                    state = reorderState,
                    key = itemState.id,
                    position = index,
                    fadesOutWhenRemoved = false,
                ) {
                    TabItem(
                        state = itemState,
                        onCloseTabClick = onCloseTabClick,
                        onSelectedTabClick = onSelectedTabClick,
                        colors = colors,
                        modifier =
                            Modifier.padding(end = spaceBetweenTabs)
                                .width(tabWidth)
                                .thenConditional(
                                    modifier = Modifier.semantics { traversalIndex = -1f },
                                    predicate = { itemState.isSelected },
                                ),
                    )
                }
            }
        }

        if (state.tabs.isNotEmpty()) {
            // When a new tab is added, scroll to the end of the list. This is done here instead of
            // in onCloseTabClick so this acts on state change which can occur from any other
            // place e.g. tabs tray.
            LaunchedEffect(state.tabs.last().id) {
                listState.scrollToItem(state.tabs.size)
            }

            // When a tab is selected, scroll to the selected tab. This is done here instead of
            // in onSelectedTabClick so this acts on state change which can occur from any other
            // place e.g. tabs tray.
            val selectedTab = state.tabs.firstOrNull { it.isSelected }
            LaunchedEffect(selectedTab?.id) {
                if (selectedTab != null) {
                    val selectedItemInfo =
                        listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == selectedTab.id }

                    if (selectedItemInfo == null || listState.isItemPartiallyVisible(selectedItemInfo)) {
                        listState.animateScrollToItem(state.tabs.indexOf(selectedTab))
                    }
                }
            }
        }
    }
}

/**
 * Calculates the width of each tab item based on available width and the number of tabs.
 *
 * @param tabCount The number of tabs to display.
 * @return The calculated width for each tab, constrained between min and max tab widths.
 */
@Composable
private fun BoxWithConstraintsScope.calculateTabWidth(tabCount: Int): Dp {
    val availableWidth = maxWidth - tabStripListContentStartPadding
    return ((availableWidth / tabCount) - spaceBetweenTabs).coerceIn(
        minimumValue = minTabStripItemWidth,
        maximumValue = maxTabStripItemWidth,
    )
}

@Composable
@Suppress("LongMethod", "CognitiveComplexMethod")
private fun TabItem(
    state: TabStripItem,
    modifier: Modifier = Modifier,
    colors: TabStripColors,
    onCloseTabClick: (id: String, isPrivate: Boolean) -> Unit,
    onSelectedTabClick: (id: String, url: String) -> Unit,
) {
    val backgroundColor = colors.tabItemBackgroundColors.get(state.isSelected)
    val closeTabLabel = stringResource(R.string.close_tab)

    // Dejavu: every tab has the outline of the address bar's field, the shown one a bolder one in the accent color.
    TabStripCard(
        modifier = modifier.height(tabItemHeight),
        backgroundColor = backgroundColor,
        border =
            BorderStroke(
                width = if (state.isSelected) selectedTabBorderWidth else 1.dp,
                color = colors.tabItemBorderColors.get(state.isSelected),
            ),
    ) {
        Row(
            modifier =
                Modifier.fillMaxSize()
                    // Dejavu: a middle-click closes the tab like its close button, and does nothing on a pinned one.
                    .closeOnMiddleClick({ onCloseTabClick(state.id, state.isPrivate) }.takeUnless { state.isPinned })
                    .clickable { onSelectedTabClick(state.id, state.url) }
                    .semantics {
                        role = Role.Tab
                        selected = state.isSelected
                        customActions =
                            listOf(
                                CustomAccessibilityAction(label = closeTabLabel) {
                                    onCloseTabClick(state.id, state.isPrivate)
                                    true
                                }
                            )
                    },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Dejavu: a tab in a container is marked with its color at its start, as on the home screen.
            if (state.containerColor != null) {
                Spacer(modifier = Modifier.size(10.dp))
                Box(
                    modifier =
                        Modifier.size(width = containerMarkWidth, height = containerMarkHeight)
                            .clip(RoundedCornerShape(containerMarkWidth / 2))
                            .background(state.containerColor)
                )
                Spacer(modifier = Modifier.size(6.dp))
            } else {
                Spacer(modifier = Modifier.size(12.dp))
            }

            Row(
                // Dejavu: sleeping tabs show faded, as on the home screen.
                modifier = Modifier.weight(1f).alpha(if (state.isAsleep) SLEEPING_TAB_ALPHA else 1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // This makes sure that isRtl is only calculated when the title changes.
                val isTitleRtl =
                    remember(state.title) {
                        BidiFormatter.getInstance().isRtl(state.title)
                    }

                TabStripIcon(
                    url = state.url,
                    icon = state.icon,
                    isPrivate = state.isPrivate,
                )

                Spacer(modifier = Modifier.size(8.dp))

                // Dejavu: the title fades out itself, the same way over every tab's background. The fade to the tab
                // background that was here cut titles off in the middle of a letter over a see-through one.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(
                        modifier =
                            Modifier.weight(1f)
                                .fillMaxHeight()
                                .fadeOutEdge(titleFadeWidth, atRight = !isTitleRtl),
                    ) {
                        Text(
                            text = state.title,
                            modifier = Modifier.align(Alignment.CenterStart),
                            color = colors.tabItemContentColors.get(state.isSelected),
                            softWrap = false,
                            maxLines = 1,
                            style = FirefoxTheme.typography.body2,
                            fontWeight = if (state.isSelected) FontWeight.Medium else FontWeight.Normal,
                        )
                    }
                }
            }

            // Dejavu: a close button no wider than the pill is tall, which leaves more of the tab to its title.
            if (state.isCloseButtonVisible) {
                val closeLabel = stringResource(id = R.string.close_tab_title, state.title)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier.size(closeButtonSize)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { onCloseTabClick(state.id, state.isPrivate) }
                            .then(
                                if (state.isSelected) {
                                    Modifier.semantics { contentDescription = closeLabel }
                                } else {
                                    Modifier.clearAndSetSemantics {}
                                }
                            ),
                ) {
                    Icon(
                        painter = painterResource(iconsR.drawable.mozac_ic_cross_20),
                        tint = colors.closeButtonColors.get(state.isSelected),
                        contentDescription = null,
                        modifier = Modifier.size(closeIconSize),
                    )
                }
                Spacer(modifier = Modifier.size(2.dp))
            } else {
                Spacer(modifier = Modifier.size(12.dp))
            }
        }
    }
}

/**
 * Dejavu: the add tab button, a round pill like the tabs, which opens a new tab with [onClick]. Holding it opens a menu
 * of [menu]'s items, as Dejavu's other menus look over the shown workspace; holding it does nothing without them.
 */
@Composable
private fun AddTabButton(
    colors: TabStripColors,
    onClick: () -> Unit,
    menu: (@Composable (dismiss: () -> Unit) -> Unit)?,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val label = stringResource(R.string.add_tab)
    Box {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.size(tabItemHeight)
                    // Dejavu: a tip shows that holding the button offers a private tab and the containers.
                    .tipTarget(Tip.TAB_BAR_NEW_TAB, TipGesture.Hold, enabled = menu != null, drawsItself = true)
                    .clip(CircleShape)
                    .background(colors.addTabButtonBackgroundColor)
                    .border(1.dp, colors.tabItemBorderColors.get(false), CircleShape)
                    .combinedClickable(
                        role = Role.Button,
                        onLongClickLabel = menu?.let { stringResource(R.string.dejavu_new_tab_in_container) },
                        onLongClick =
                            menu?.let {
                                {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    Tips.done(Tip.TAB_BAR_NEW_TAB)
                                    menuOpen = true
                                }
                            },
                        onClick = onClick,
                    )
                    .semantics { contentDescription = label },
        ) {
            Icon(
                painter = painterResource(iconsR.drawable.mozac_ic_plus_24),
                tint = colors.addTabButtonColor,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
        if (menu != null) {
            CompositionLocalProvider(LocalPopupTheme provides shownPopupTheme()) {
                DejavuDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    menu { menuOpen = false }
                }
            }
        }
    }
}

/**
 * Dejavu: fades the tabs out at each edge of the list that more tabs are scrolled past, so the list shows that it goes
 * on instead of cutting a tab off. Each fade grows with how much is hidden past its edge, up to [scrollFadeWidth], so a
 * list scrolled by a few pixels does not fade its first tab.
 */
private fun Modifier.scrollFade(listState: LazyListState): Modifier {
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val maxWidth = scrollFadeWidth.toPx().coerceAtMost(size.width / 2)
            val atStart = listState.hiddenAtStart().coerceAtMost(maxWidth)
            val atEnd = listState.hiddenAtEnd().coerceAtMost(maxWidth)
            val isRtl = layoutDirection == LayoutDirection.Rtl
            val left = if (isRtl) atEnd else atStart
            val right = if (isRtl) atStart else atEnd
            if (left > 0f) {
                drawRect(
                    brush = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = left),
                    size = Size(left, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (right > 0f) {
                drawRect(
                    brush =
                        Brush.horizontalGradient(
                            colors = listOf(Color.Black, Color.Transparent),
                            startX = size.width - right,
                            endX = size.width,
                        ),
                    topLeft = Offset(size.width - right, 0f),
                    size = Size(right, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
}

/** Dejavu: the pixels of the list scrolled past its start, or [Float.MAX_VALUE] once a whole tab is. */
private fun LazyListState.hiddenAtStart(): Float =
    if (firstVisibleItemIndex > 0) Float.MAX_VALUE else firstVisibleItemScrollOffset.toFloat()

/** Dejavu: the pixels of the list left past its end, or [Float.MAX_VALUE] while a whole tab is. */
private fun LazyListState.hiddenAtEnd(): Float {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return 0f
    if (last.index < info.totalItemsCount - 1) return Float.MAX_VALUE
    return (last.offset + last.size + info.afterContentPadding - info.viewportEndOffset).toFloat().coerceAtLeast(0f)
}

/** Dejavu: fades the content out over [fadeWidth] at one edge, to what is behind it, whatever that is. */
private fun Modifier.fadeOutEdge(fadeWidth: Dp, atRight: Boolean): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val width = fadeWidth.toPx().coerceAtMost(size.width)
            val left = if (atRight) size.width - width else 0f
            drawRect(
                brush =
                    Brush.horizontalGradient(
                        colors = listOf(Color.Black, Color.Transparent),
                        startX = if (atRight) left else width,
                        endX = if (atRight) size.width else 0f,
                    ),
                topLeft = Offset(left, 0f),
                size = Size(width, size.height),
                blendMode = BlendMode.DstIn,
            )
        }

/**
 * Displays the icon for a tab in the tab strip.
 *
 * @param url The URL of the tab, used to load its site's icon if no icon is provided.
 * @param icon The tab's favicon bitmap, if available.
 * @param isPrivate Dejavu: whether the tab is private, whose icon is never fetched by itself.
 */
@Composable
private fun TabStripIcon(
    url: String,
    icon: Bitmap?,
    isPrivate: Boolean,
) {
    Box(
        modifier = Modifier.size(tabStripIconSize).clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null && !icon.isRecycled) {
            Image(
                bitmap = icon.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(tabStripIconSize).clip(CircleShape),
            )
        } else if (url == ABOUT_HOME_URL) {
            Favicon(
                imageResource = R.drawable.ic_firefox,
                size = tabStripIconSize,
            )
        } else {
            // Dejavu: the site's icon as on the home screen, fetched from the site for a tab that never loaded here.
            SiteIcon(
                url = url,
                size = tabStripIconSize,
                isPrivate = isPrivate,
            )
        }
    }
}

private fun closeTab(
    numberOfTabs: Int,
    isPrivate: Boolean,
    tabsUseCases: TabsUseCases,
    tabId: String,
    onLastTabClose: (isPrivate: Boolean) -> Unit,
    onCloseTabClick: (isPrivate: Boolean) -> Unit,
) {
    val isLastTab = numberOfTabs == 1
    if (isLastTab) {
        onLastTabClose(isPrivate)
    }
    tabsUseCases.removeTab(tabId)
    if (!isLastTab) {
        onCloseTabClick(isPrivate)
    }
    TabStripMetrics.closeTab.record()
}

private class TabUIStateParameterProvider :
    ThemedValueProvider<TabStripState>(
        sequenceOf(
            TabStripState(
                listOf(
                    TabStripItem(
                        id = "1",
                        title = "Tab 1",
                        url = "https://www.mozilla.org",
                        isPrivate = false,
                        isSelected = false,
                    ),
                    TabStripItem(
                        id = "2",
                        title = "Tab 2 with a very long title that should be truncated",
                        url = "https://www.mozilla.org",
                        isPrivate = false,
                        isSelected = false,
                    ),
                    TabStripItem(
                        id = "3",
                        title = "Selected tab",
                        url = "https://www.mozilla.org",
                        isPrivate = false,
                        isSelected = true,
                    ),
                    TabStripItem(
                        id = "p1",
                        title = "Private tab 1",
                        url = "https://www.mozilla.org",
                        isPrivate = true,
                        isSelected = false,
                    ),
                    TabStripItem(
                        id = "p2",
                        title = "Private selected tab",
                        url = "https://www.mozilla.org",
                        isPrivate = true,
                        isSelected = true,
                    ),
                ),
                isPrivateMode = false,
                tabCounterMenuItems = emptyList(),
            )
        )
    )

@Preview(device = Devices.PIXEL_TABLET)
@Composable
private fun TabStripPreview(
    @PreviewParameter(TabUIStateParameterProvider::class) tabStripState: ThemedValue<TabStripState>
) {
    FirefoxTheme(tabStripState.theme) {
        TabStripContentPreview(
            tabStripState.value.tabs.filter {
                if (tabStripState.theme == Theme.Private) {
                    it.isPrivate
                } else {
                    !it.isPrivate
                }
            }
        )
    }
}

@Composable
private fun TabStripContentPreview(tabs: List<TabStripItem>) {
    Surface(modifier = Modifier.fillMaxWidth().height(dimensionResource(id = R.dimen.tab_strip_height))) {
        TabStripContent(
            state =
                TabStripState(
                    tabs = tabs,
                    isPrivateMode = false,
                    tabCounterMenuItems = emptyList(),
                ),
            colors = TabStripColors.default(),
            onAddTabClick = {},
            onCloseTabClick = { _, _ -> },
            onSelectedTabClick = { _, _ -> },
            onMove = { _, _, _ -> },
            onTabCounterClick = {},
        )
    }
}

@Preview(device = Devices.PIXEL_TABLET)
@Composable
private fun TabStripPreview(@PreviewParameter(PreviewThemeProvider::class) theme: Theme) {
    val browserStore = BrowserStore()

    FirefoxTheme(theme) {
        Surface(modifier = Modifier.fillMaxWidth().height(dimensionResource(id = R.dimen.tab_strip_height))) {
            TabStrip(
                appStore = AppStore(),
                browserStore = browserStore,
                tabsUseCases = TabsUseCases(browserStore),
                hideWhenKeyboardShown = false,
                onAddTabClick = {
                    val tab = createTab(url = "www.example.com")
                    browserStore.dispatch(TabListAction.AddTabAction(tab))
                },
                onLastTabClose = {},
                onCloseTabClick = {},
                onSelectedTabClick = {},
                onTabCounterClick = {},
            )
        }
    }
}
