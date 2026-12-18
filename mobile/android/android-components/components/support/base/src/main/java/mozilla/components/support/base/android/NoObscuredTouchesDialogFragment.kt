/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package mozilla.components.support.base.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.Window
import android.widget.Toast
import androidx.annotation.CallSuper
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.content.ContextCompat
import mozilla.components.support.base.R

@VisibleForTesting internal const val OBSCURED_TOUCH_NOTICE_INTERVAL_MS = 3500L

/**
 * [AppCompatDialogFragment] that responds to touches only if not obscured.
 *
 * So that other apps' overlays, like screen filters, do not leave it unanswerable, they are hidden while it shows from
 * Android 12, and a touch it ignores because another window covers it shows a message saying why.
 */
open class NoObscuredTouchesDialogFragment : AppCompatDialogFragment() {
    private var lastObscuredTouchNotice: Long? = null

    @CallSuper
    override fun onStart() {
        super.onStart()
        val window = dialog?.window ?: return
        window.decorView.filterTouchesWhenObscured = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canHideOverlays(window.context)) {
            window.setHideOverlayWindows(true)
        }
        val callback = window.callback
        if (callback != null && callback !is ObscuredTouchesCallback) {
            window.callback = ObscuredTouchesCallback(callback) { event -> onObscuredTouch(window, event) }
        }
    }

    /** Says why a touch on the dialog in [window], ignored because another window covers it, did nothing. */
    @VisibleForTesting
    internal fun onObscuredTouch(window: Window, event: MotionEvent) {
        val decorView = window.decorView
        val onDialog = event.x >= 0 && event.y >= 0 && event.x < decorView.width && event.y < decorView.height
        val now = SystemClock.elapsedRealtime()
        val last = lastObscuredTouchNotice
        if (!onDialog || (last != null && now - last < OBSCURED_TOUCH_NOTICE_INTERVAL_MS)) {
            return
        }
        lastObscuredTouchNotice = now

        val context = window.context
        val appName = context.applicationInfo.loadLabel(context.packageManager)
        val toast =
            Toast.makeText(
                context,
                context.getString(R.string.mozac_support_base_obscured_touch_ignored, appName),
                Toast.LENGTH_LONG,
            )
        // Until Android 11 the toast is a window of this app as well: away from the tap, it cannot cover the next one.
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R &&
                event.rawY > context.resources.displayMetrics.heightPixels / 2
        ) {
            toast.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, toast.yOffset)
        }
        toast.show()
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun canHideOverlays(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.HIDE_OVERLAY_WINDOWS) ==
            PackageManager.PERMISSION_GRANTED
}

/**
 * Passes every call to [delegate], and calls [onObscuredTouch] for each touch that starts covered by another window.
 */
@VisibleForTesting
internal class ObscuredTouchesCallback(
    @get:VisibleForTesting internal val delegate: Window.Callback,
    private val onObscuredTouch: (MotionEvent) -> Unit,
) : Window.Callback by delegate {
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.flags and MotionEvent.FLAG_WINDOW_IS_OBSCURED != 0) {
            onObscuredTouch(event)
        }
        return delegate.dispatchTouchEvent(event)
    }
}
