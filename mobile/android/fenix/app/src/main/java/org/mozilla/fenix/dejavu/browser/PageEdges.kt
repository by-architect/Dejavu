/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import org.mozilla.fenix.R

private const val NAVIGATION_BAR_COVER_TAG = "dejavu_navigation_bar_cover"

/**
 * Lets the browser run from edge to edge, keeping [this] browser layout clear only of system bars and display cutouts
 * at its sides. Dejavu's bars keep themselves clear of the status bar and the navigation bar while they show, and of
 * nothing while they are hidden over pages; pages keep clear of them too, see [pageRoomFromSystemBars]. [onBarsChanged]
 * runs once that room changes, also as the keyboard shows or hides over the navigation bar, as the place of the page
 * depends on it. A video shown full screen gets the whole screen.
 */
fun View.padForSystemBarsAtSides(window: Window, onBarsChanged: () -> Unit) {
    var bars: Triple<Int, Int, Boolean>? = null
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val sides = if (window.isFullScreen) {
            Insets.NONE
        } else {
            insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        }
        view.updatePadding(left = sides.left, right = sides.right)
        val heights = Triple(
            insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()).top,
            insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom,
            insets.isVisible(WindowInsetsCompat.Type.ime()),
        )
        if (heights != bars) {
            bars = heights
            // Not once the layout is gone, as when a link opened in a private tab rebuilt the screen meanwhile.
            view.post { if (view.isAttachedToWindow) onBarsChanged() }
        }
        insets
    }
    ViewCompat.requestApplyInsets(this)
}

/**
 * The room a page keeps from the system bars over [this] view while they show, in pixels, above it and below it: the
 * [statusBarRoom] Dejavu's bars keep below the status bar, and the navigation bar's height unless the keyboard covers
 * it. Dejavu's bars scroll away over the page, but the page stays clear of the icons of the system bars (#325). None
 * while the system bars are hidden over pages or for a video shown full screen.
 */
internal fun View.pageRoomFromSystemBars(statusBarRoom: Int): Pair<Int, Int> {
    val insets = ViewCompat.getRootWindowInsets(this) ?: return 0 to 0
    val top = if (insets.getInsets(WindowInsetsCompat.Type.statusBars()).top > 0) statusBarRoom else 0
    val bottom = if (insets.isVisible(WindowInsetsCompat.Type.ime())) {
        0
    } else {
        insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
    }
    return top to bottom
}

/**
 * Keeps the content of [this] view, at the bottom of the browser, above the navigation bar while it shows. Above the
 * keyboard, the navigation bar is out of the way. A view [contentHeight] tall, like the find in page bar, grows by the
 * room it keeps, so its content keeps its height.
 */
fun View.padForNavigationBar(contentHeight: Int? = null) {
    val ownPadding = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bar = if (insets.isVisible(WindowInsetsCompat.Type.ime())) {
            0
        } else {
            insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        }
        view.updatePadding(bottom = ownPadding + bar)
        contentHeight?.let { height ->
            view.layoutParams?.takeIf { it.height != height + ownPadding + bar }?.let {
                view.updateLayoutParams { this.height = height + ownPadding + bar }
            }
        }
        insets
    }
    ViewCompat.requestApplyInsets(this)
}

/**
 * Adds a cover over the part of the page behind the navigation bar to [this] browser layout, right above [above] and
 * below the bars. The page keeps above the navigation bar, see [pageRoomFromSystemBars], but while the address bar
 * shows above it, it pushes the page down that far behind the navigation bar. The cover is as tall as the navigation
 * bar while the page keeps clear of it, in the color of the window until [tintNavigationBarCover] gives it another.
 */
fun CoordinatorLayout.addNavigationBarCover(above: View, window: Window) {
    if (findViewWithTag<View>(NAVIGATION_BAR_COVER_TAG) != null) return
    val cover = View(context).apply {
        tag = NAVIGATION_BAR_COVER_TAG
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setBackgroundColor(windowColor(context))
    }
    val layoutParams = CoordinatorLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0).apply {
        gravity = Gravity.BOTTOM
    }
    addView(cover, indexOfChild(above) + 1, layoutParams)
    ViewCompat.setOnApplyWindowInsetsListener(cover) { view, insets ->
        val bar = if (window.isFullScreen || insets.isVisible(WindowInsetsCompat.Type.ime())) {
            0
        } else {
            insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        }
        view.updateLayoutParams { height = bar }
        insets
    }
}

/** Turns the cover added by [addNavigationBarCover] to [color], or to the window's color again for `null`. */
internal fun CoordinatorLayout.tintNavigationBarCover(color: Int?) {
    findViewWithTag<View>(NAVIGATION_BAR_COVER_TAG)?.setBackgroundColor(color ?: windowColor(context))
}

/** The color of the window behind the browser, which shows around pages that do not tint it. */
private fun windowColor(context: Context): Int {
    val value = TypedValue()
    val resolved = context.theme.resolveAttribute(android.R.attr.windowBackground, value, true)
    val isColor = value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT
    return if (resolved && isColor) value.data else ContextCompat.getColor(context, R.color.fx_mobile_surface)
}

/**
 * The height of the status bar over [this] view, or of a camera cutout, which Dejavu's bars keep below. 0 while the
 * status bar is hidden over pages, or before it is known.
 */
internal val View.statusBarHeight: Int
    get() = ViewCompat.getRootWindowInsets(this)
        ?.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())?.top ?: 0

/** The height of the status bar shown over [this] view, or 0 while it is hidden or not known. */
internal val View.shownStatusBarHeight: Int
    get() = ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0

/**
 * The height of the navigation bar at the bottom of [this] view, which Dejavu's bars keep above. 0 while it is hidden
 * over pages, or before it is known.
 */
internal val View.navigationBarHeight: Int
    get() = ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0

/** The height of the navigation bar shown at the bottom of [this] view, or 0 while it is hidden or not known. */
internal val View.shownNavigationBarHeight: Int
    get() = ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0

/** Whether a video or page is shown full screen, the system bars hidden over it. */
internal val Window.isFullScreen: Boolean
    get() = attributes.flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS != 0
