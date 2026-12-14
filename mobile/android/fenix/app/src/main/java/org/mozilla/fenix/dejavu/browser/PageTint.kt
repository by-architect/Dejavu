/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.graphics.Bitmap
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import androidx.compose.runtime.snapshotFlow
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.EngineView
import mozilla.components.concept.toolbar.ScrollableToolbar
import mozilla.components.lib.state.ext.flow
import org.mozilla.fenix.components.AppStore
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.captureColumn
import org.mozilla.geckoview.captureRow
import org.mozilla.geckoview.captureTopEdge

private const val EDGE_SAMPLES = 24
private const val SETTLE_MS = 120L
private const val LATER_LOOKS = 5
private const val LATER_LOOK_MS = 1_000L
private const val REMEMBERED_TABS = 32

// Colors this close count as one, so a page's background wins over a logo or text crossing its top edge.
private const val COLOR_BUCKET = 0xF0F0F0
private const val OPAQUE = 0xFF shl 24

// What the engine fills the part of a page it has not painted yet with, as long as no page color is known.
private const val DARK_CLEAR = 0xFF2A2A2E.toInt()

/**
 * Paints what shows above the page, behind Dejavu's address bar and the status bar, in the color along the page's top
 * edge, so the address bar floats over the page as in Candy instead of over a band in the app's color, and what shows
 * below it, behind the navigation bar, in the color along its bottom edge. The status bar's icons turn dark over light
 * pages and light over dark ones; the navigation bar's icons do the same over the color below the page. While a search
 * screen covers the page, they follow the app's theme again, and so does all of it while a split view shows two pages
 * between bars that stay in place, or while the user turned [matchPageColor] off in Customize. What the engine fills
 * the part of the page it has not painted yet with, as the sidebar is resized and the page with it, takes the color
 * along the page's side, so that part shows as more of the page instead of a strip in the color of the theme.
 *
 * @param behindPage The view whose background shows above the page.
 * @param layout The browser layout holding the cover behind the navigation bar, see [addNavigationBarCover].
 * @param matchPageColor Whether the bars take the color of the page at all, or keep the colors of the workspace.
 * @param restoreTheme Gives the status bar the icons of the app's theme back.
 */
internal class PageTint(
    private val window: Window,
    private val engineView: EngineView,
    private val behindPage: View,
    private val layout: CoordinatorLayout,
    private val matchPageColor: StateFlow<Boolean>,
    private val restoreTheme: () -> Unit,
) {
    private var tinted: Pair<Int, Int>? = null
    private var clearedTo: Int? = null
    private var untintedEngine: Drawable? = null
    private val untinted = behindPage.background

    /** Follows the page of the selected tab of [browserStore] while [owner] is resumed. */
    fun start(owner: LifecycleOwner, browserStore: BrowserStore, appStore: AppStore) {
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val searches = appStore.flow().map { it.searchState.isSearchActive }.distinctUntilChanged()
                val splits = snapshotFlow { SplitScreen.shown?.tabIds }.distinctUntilChanged()
                merge(pageChanges(browserStore), pageMoves(), searches, splits, matchPageColor).collectLatest {
                    if (!matchPageColor.value) {
                        untint()
                        return@collectLatest
                    }
                    if (appStore.state.searchState.isSearchActive) {
                        restoreTheme()
                        return@collectLatest
                    }
                    val tab = browserStore.state.selectedTab ?: return@collectLatest
                    if (SplitScreen.shown?.tabIds?.contains(tab.id) == true) {
                        untint()
                        return@collectLatest
                    }
                    // A tab shown again takes its color at once, before its page is pictured.
                    rememberedColors[tab.id]?.let(::tint)
                    if (!tab.content.firstContentfulPaint || window.isFullScreen) return@collectLatest
                    // Waits for the page to settle, as scrolling and loading keep changing what is at its top, then
                    // looks again every second while the page loads or its colors still change, as styles and add-ons
                    // like Dark Reader may change them. Each look makes the engine draw a frame of the page for it.
                    delay(SETTLE_MS)
                    var seen = tintLike(tab.id)
                    repeat(LATER_LOOKS) {
                        delay(LATER_LOOK_MS)
                        val now = tintLike(tab.id)
                        if (now == seen && browserStore.state.selectedTab?.content?.loading != true) {
                            return@collectLatest
                        }
                        seen = now
                    }
                }
            }
        }
    }

    private fun pageChanges(store: BrowserStore): Flow<ShownPage?> = store.flow()
        .map { state ->
            state.selectedTab?.let { tab ->
                ShownPage(
                    tabId = tab.id,
                    url = tab.content.url,
                    loading = tab.content.loading,
                    painted = tab.content.firstContentfulPaint,
                    scrollY = tab.readerState.scrollY,
                )
            }
        }
        .distinctUntilChanged()

    /**
     * Where the page is in the window, and how far the bars over it moved, as they scroll away and back: the bar below
     * pages scrolls away without moving the page, but shows another part of it above the navigation bar.
     */
    private fun pageMoves(): Flow<Pair<Int, Int>> = callbackFlow {
        val view = engineView.asView()
        val location = IntArray(2)
        var place: Pair<Int, Int>? = null
        val listener = ViewTreeObserver.OnPreDrawListener {
            view.getLocationInWindow(location)
            val bars = layout.children.filter { it is ScrollableToolbar }.sumOf { it.translationY.roundToInt() }
            val now = location[1] to bars
            if (now != place) {
                place = now
                trySend(now)
            }
            true
        }
        val observer = view.viewTreeObserver
        observer.addOnPreDrawListener(listener)
        awaitClose {
            (if (observer.isAlive) observer else view.viewTreeObserver).removeOnPreDrawListener(listener)
        }
    }

    /**
     * Tints like the page of the tab with [tabId] shows at its top and bottom edges now, remembers those colors for the
     * tab and returns them; `null` when the page could not be pictured.
     */
    private suspend fun tintLike(tabId: String): PageColors? {
        val view = geckoView()
        if (view == null || !view.isAttachedToWindow) return null
        val edge = captureTopEdge(view, EDGE_SAMPLES)?.valueOrNull() ?: return null
        val top = edge.topEdgeColor()
        edge.recycle()
        val row = captureRow(view, view.height - 1, EDGE_SAMPLES)?.valueOrNull()
        val side = captureColumn(view, view.width - 1, EDGE_SAMPLES)?.valueOrNull()
        val colors = PageColors(top, bottom = row?.topEdgeColor() ?: top, side = side?.sideColor() ?: top)
        row?.recycle()
        side?.recycle()
        rememberedColors.put(tabId, colors)
        tint(colors)
        return colors
    }

    private fun tint(colors: PageColors) {
        val isLightPage = isLight(colors.top)
        val edges = colors.top to colors.bottom
        if (edges != tinted) {
            tinted = edges
            behindPage.setBackgroundColor(colors.top)
            layout.tintNavigationBarCover(colors.bottom)
        }
        if (colors.side != clearedTo) {
            clearedTo = colors.side
            geckoView()?.let { view ->
                // The view's own white shows where its surface is not as big as the view yet, the engine's fill where
                // it has not painted its bigger surface yet. Only the fill changes: covering the view, as
                // coverUntilFirstPaint does, would hide a page that already painted until the next one loads.
                if (untintedEngine == null) untintedEngine = view.background
                view.setBackgroundColor(colors.side)
                view.session?.compositorController?.clearColor = colors.side
            }
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightPage
            isAppearanceLightNavigationBars = isLight(colors.bottom)
        }
    }

    private fun untint() {
        if (tinted != null) {
            tinted = null
            behindPage.background = untinted
            layout.tintNavigationBarCover(null)
        }
        if (clearedTo != null) {
            clearedTo = null
            geckoView()?.let { view ->
                view.background = untintedEngine
                untintedEngine = null
                val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                view.session?.compositorController?.clearColor =
                    if (night == Configuration.UI_MODE_NIGHT_YES) DARK_CLEAR else Color.WHITE
            }
        }
        restoreTheme()
    }

    private fun geckoView() =
        (engineView.asView() as? ViewGroup)?.children?.firstOrNull { it is GeckoView } as? GeckoView

    private data class ShownPage(
        val tabId: String,
        val url: String,
        val loading: Boolean,
        val painted: Boolean,
        val scrollY: Int?,
    )

    companion object {
        private val rememberedColors = LruCache<String, PageColors>(REMEMBERED_TABS)

        /** Shows the tab with [tabId] with [color] above its page, until its page is pictured again. */
        fun rememberColor(tabId: String, color: Int) {
            rememberedColors.put(tabId, PageColors(
                color,
                bottom = rememberedColors[tabId]?.bottom ?: color,
                side = rememberedColors[tabId]?.side ?: color,
            ))
        }
    }
}

/** The colors along the top edge of a page, along its bottom edge, above the navigation bar, and along its side. */
private data class PageColors(val top: Int, val bottom: Int, val side: Int)

/** Whether dark text and icons stand out more than light ones on [color]. */
private fun isLight(color: Int): Boolean =
    ColorUtils.calculateContrast(Color.BLACK, color) > ColorUtils.calculateContrast(Color.WHITE, color)

/** The color most of the top row of [this] picture has: the page's background there, not a logo or text crossing it. */
internal fun Bitmap.topEdgeColor(): Int {
    val row = IntArray(width).also { getPixels(it, 0, width, 0, 0, width, 1) }
    return row.groupBy { it and COLOR_BUCKET }.maxBy { it.value.size }.value.first() or OPAQUE
}

/** The color most of the column of [this] picture has: the page's background at its side, not what crosses it. */
internal fun Bitmap.sideColor(): Int {
    val column = IntArray(height).also { getPixels(it, 0, 1, 0, 0, 1, height) }
    return column.groupBy { it and COLOR_BUCKET }.maxBy { it.value.size }.value.first() or OPAQUE
}
