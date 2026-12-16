/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.Window
import java.lang.ref.WeakReference
import org.mozilla.fenix.dejavu.settings.DejavuSettings

/**
 * Asks for the screen's fastest refresh rate while the user touches Dejavu and for a moment after, so scrolling and
 * flings are drawn at 90 or 120 Hz, as Chrome does. Some phones keep apps that do not ask for it at 60 Hz (#333).
 * Pages left alone go back to the rate the phone picks, which saves battery. Off with
 * [DejavuSettings.highRefreshRate].
 */
internal object HighRefreshRate {
    private const val HOLD_MS = 3_000L
    private const val MIN_FAST_RATE = 61f

    private val handler = Handler(Looper.getMainLooper())
    private var boosted: WeakReference<Window>? = null
    private val release = Runnable {
        boosted?.get()?.let { prefer(it, 0) }
        boosted = null
    }

    /** Called with every touch event [event] the activity of [window] dispatches. */
    fun onTouch(window: Window, event: MotionEvent?) {
        if (DejavuSettings.peek()?.highRefreshRate?.value == false) {
            handler.removeCallbacks(release)
            release.run()
            return
        }
        when (event?.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handler.removeCallbacks(release)
                val mode = fastestMode(window) ?: return
                boosted?.get()?.takeIf { it !== window }?.let { prefer(it, 0) }
                prefer(window, mode)
                boosted = WeakReference(window)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (boosted != null) {
                handler.removeCallbacks(release)
                handler.postDelayed(release, HOLD_MS)
            }
        }
    }

    /** The fastest mode at the screen's current resolution, or `null` when the screen has no rate above 60 Hz. */
    private fun fastestMode(window: Window): Int? {
        val display = window.decorView.display ?: return null
        val current = display.mode
        val fastest = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate }
        return fastest?.takeIf { it.refreshRate >= MIN_FAST_RATE }?.modeId
    }

    private fun prefer(window: Window, modeId: Int) {
        val attributes = window.attributes
        if (attributes.preferredDisplayModeId == modeId) return
        attributes.preferredDisplayModeId = modeId
        window.attributes = attributes
    }
}
