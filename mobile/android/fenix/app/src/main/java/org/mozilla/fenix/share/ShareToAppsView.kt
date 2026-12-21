/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.share

import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeRect
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.children
import org.mozilla.fenix.databinding.ShareToAppsBinding
import org.mozilla.fenix.dejavu.discover.Tip
import org.mozilla.fenix.dejavu.discover.TipGesture
import org.mozilla.fenix.dejavu.discover.TipHost
import org.mozilla.fenix.dejavu.discover.TipScreen
import org.mozilla.fenix.dejavu.discover.TipTarget
import org.mozilla.fenix.dejavu.discover.Tips
import org.mozilla.fenix.share.listadapters.AppShareAdapter
import org.mozilla.fenix.share.listadapters.AppShareOption
import org.mozilla.fenix.theme.DefaultThemeProvider
import org.mozilla.fenix.theme.FirefoxTheme

/** Callbacks for possible user interactions on the [ShareCloseView] */
interface ShareToAppsInteractor {
    fun onShareToApp(appToShareTo: AppShareOption)

    // Dejavu: holding an app offers to add a share action, which shares to it in one tap.
    fun onAddToActions(app: AppShareOption)
}

class ShareToAppsView(
    containerView: ViewGroup,
    interactor: ShareToAppsInteractor,
) {

    private val adapter = AppShareAdapter(interactor)
    private val recentAdapter = AppShareAdapter(interactor)
    private var binding: ShareToAppsBinding =
        ShareToAppsBinding.inflate(
            LayoutInflater.from(containerView.context),
            containerView,
            true,
        )

    init {
        binding.appsList.adapter = adapter
        binding.recentAppsList.adapter = recentAdapter
    }

    internal fun showShareTip(container: ViewGroup) {
        val overlay = ComposeView(container.context)
        container.addView(overlay, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        overlay.setContent {
            DisposableEffect(overlay) {
                val observer = container.viewTreeObserver
                fun place() {
                    val target = shareTipTarget(binding.recentAppsList.children + binding.appsList.children)
                    if (target == null) Tips.remove(overlay) else Tips.place(overlay, target)
                }
                val layout = ViewTreeObserver.OnGlobalLayoutListener(::place)
                val scroll = ViewTreeObserver.OnScrollChangedListener(::place)
                observer.addOnGlobalLayoutListener(layout)
                observer.addOnScrollChangedListener(scroll)
                place()
                onDispose {
                    if (observer.isAlive) {
                        observer.removeOnGlobalLayoutListener(layout)
                        observer.removeOnScrollChangedListener(scroll)
                    }
                    Tips.remove(overlay)
                }
            }
            FirefoxTheme(theme = DefaultThemeProvider.provideTheme()) {
                TipHost(TipScreen.SHARE, allowed = true, modifier = Modifier.fillMaxSize(), drawsTargets = true)
            }
        }
    }

    fun setShareTargets(targets: List<AppShareOption>) {
        binding.progressBar.visibility = View.GONE

        binding.appsList.visibility = View.VISIBLE
        adapter.submitList(targets)
    }

    fun setRecentShareTargets(recentTargets: List<AppShareOption>) {
        if (recentTargets.isEmpty()) {
            binding.recentAppsContainer.visibility = View.GONE
            return
        }
        binding.progressBar.visibility = View.GONE

        binding.recentAppsContainer.visibility = View.VISIBLE
        recentAdapter.submitList(recentTargets)
    }
}

internal fun shareTipTarget(items: Sequence<View>): TipTarget? {
    val rect = Rect()
    // Copy link cannot be held, and the horizontal list also lays out apps outside the window.
    val app = items.firstOrNull {
        it.isShown && it.isLongClickable && it.getLocalVisibleRect(rect) &&
            rect.width() == it.width && rect.height() == it.height
    } ?: return null
    val location = IntArray(2)
    app.getLocationInWindow(location)
    rect.offsetTo(location[0], location[1])
    val tip = Tip.SHARE_APP
    return TipTarget(tip, TipGesture.Hold, tip.text, 0.5f, rect.toComposeRect(), app.width, app.height, drawsItself = false)
}
