/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import android.os.Bundle
import androidx.annotation.IdRes
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.navOptions
import kotlin.math.PI
import kotlin.math.cos
import org.mozilla.fenix.R

/** How a settings screen comes in and goes back: from the side, as Firefox's own settings screens do. */
internal val SETTINGS_SLIDE: NavOptions = navOptions {
    anim {
        enter = R.anim.slide_in_right
        exit = R.anim.slide_out_left
        popEnter = R.anim.slide_in_left
        popExit = R.anim.slide_out_right
    }
}

/** Opens the settings screen, graph or action [destination] with [args], sliding in from the side. */
internal fun NavController.slideTo(@IdRes destination: Int, args: Bundle? = null) =
    navigate(destination, args, SETTINGS_SLIDE)

// The length and the pace of R.anim.slide_in_right and the other slides of SETTINGS_SLIDE.
private const val SLIDE_MS = 275
private val SlidePace = Easing { 1f - (1f - it) * (1f - it) }
private val FadePace = Easing { (cos((it + 1f) * PI) / 2f + 0.5f).toFloat() }

private fun slideIn(from: Int): EnterTransition =
    slideInHorizontally(tween(SLIDE_MS, easing = SlidePace)) { it * from / 2 } +
        fadeIn(tween(SLIDE_MS, easing = FadePace))

private fun slideOut(to: Int): ExitTransition =
    slideOutHorizontally(tween(SLIDE_MS, easing = SlidePace)) { it * to / 2 } +
        fadeOut(tween(SLIDE_MS, easing = FadePace))

/**
 * [SETTINGS_SLIDE] for the screens of a page's own Compose navigation, like the bookmarks' folders and editing
 * screens, which would otherwise fade slowly into each other.
 */
internal object PageSlide {
    val enter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = { slideIn(from = 1) }
    val exit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = { slideOut(to = -1) }
    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = { slideIn(from = -1) }
    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = { slideOut(to = 1) }

    /** The same slide between two contents shown in each other's place, like folders, the other way when [back]. */
    fun between(back: Boolean): ContentTransform {
        val from = if (back) -1 else 1
        return ContentTransform(slideIn(from = from), slideOut(to = -from), sizeTransform = null)
    }
}
