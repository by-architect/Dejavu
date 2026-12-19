/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding

/**
 * Lets the browser run from edge to edge, keeping [this] browser layout clear only of system bars and display cutouts
 * at its sides. [onBarsChanged] updates the page when the bars or keyboard appear or disappear.
 * A video shown full screen gets the whole screen.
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
 * Space for visible system bars in fixed layouts. With scrolling toolbars, only the navigation bar stays reserved
 * for the page's fixed controls. The keyboard already covers it while typing.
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
