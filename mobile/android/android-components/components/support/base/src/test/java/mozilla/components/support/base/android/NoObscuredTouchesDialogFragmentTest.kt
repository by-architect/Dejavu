/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package mozilla.components.support.base.android

import android.Manifest.permission.HIDE_OVERLAY_WINDOWS
import android.app.Application
import android.app.Dialog
import android.os.Build
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Window
import android.view.WindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import mozilla.components.support.base.R
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowToast

@RunWith(AndroidJUnit4::class)
class NoObscuredTouchesDialogFragmentTest {

    @Test
    fun `WHEN the dialog starts THEN it ignores touches while another window covers it`() {
        val dialog = startDialog()

        assertTrue(dialog.window!!.decorView.filterTouchesWhenObscured)
    }

    @Test
    fun `WHEN the dialog starts again THEN its window callback is wrapped only once`() {
        val dialog = Dialog(testContext)
        val original = dialog.window!!.callback
        val fragment = fragmentWith(dialog)

        fragment.onStart()
        fragment.onStart()

        val callback = dialog.window!!.callback as ObscuredTouchesCallback
        assertSame(original, callback.delegate)
    }

    @Test
    fun `GIVEN the permission to hide overlays WHEN the dialog starts THEN other apps' overlays are hidden while it shows`() {
        shadowOf(testContext as Application).grantPermissions(HIDE_OVERLAY_WINDOWS)

        val dialog = startDialog()

        assertTrue(hidesOverlays(dialog.window!!))
    }

    @Test
    fun `GIVEN no permission to hide overlays WHEN the dialog starts THEN overlays stay`() {
        shadowOf(testContext as Application).denyPermissions(HIDE_OVERLAY_WINDOWS)

        val dialog = startDialog()

        assertFalse(hidesOverlays(dialog.window!!))
        assertTrue(dialog.window!!.decorView.filterTouchesWhenObscured)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.O_MR1])
    fun `GIVEN Android 8_1 WHEN the dialog starts and a covered tap on its lower half is ignored THEN overlays stay and the message shows at the top`() {
        shadowOf(testContext as Application).grantPermissions(HIDE_OVERLAY_WINDOWS)
        val dialog = startDialog()
        val window = dialog.window!!
        window.decorView.layout(0, 0, WIDTH, testContext.resources.displayMetrics.heightPixels)

        (window.callback as ObscuredTouchesCallback).dispatchTouchEvent(
            touch(y = testContext.resources.displayMetrics.heightPixels - 10f)
        )

        assertFalse(hidesOverlays(window))
        assertEquals(1, ShadowToast.shownToastCount())
        assertEquals(Gravity.TOP, ShadowToast.getLatestToast().gravity and Gravity.VERTICAL_GRAVITY_MASK)
    }

    @Test
    fun `WHEN a covered tap on the dialog is ignored THEN a message says why`() {
        val window = laidOutWindow()

        NoObscuredTouchesDialogFragment().onObscuredTouch(window, touch())

        val appName = testContext.applicationInfo.loadLabel(testContext.packageManager)
        assertEquals(
            testContext.getString(R.string.mozac_support_base_obscured_touch_ignored, appName),
            ShadowToast.getTextOfLatestToast(),
        )
    }

    @Test
    fun `WHEN covered taps follow each other THEN the message shows again only once the last one is gone`() {
        val window = laidOutWindow()
        val fragment = NoObscuredTouchesDialogFragment()

        fragment.onObscuredTouch(window, touch())
        fragment.onObscuredTouch(window, touch())
        assertEquals(1, ShadowToast.shownToastCount())

        ShadowSystemClock.advanceBy(Duration.ofMillis(OBSCURED_TOUCH_NOTICE_INTERVAL_MS))
        fragment.onObscuredTouch(window, touch())
        assertEquals(2, ShadowToast.shownToastCount())
    }

    @Test
    fun `WHEN a covered tap is outside the dialog THEN no message shows`() {
        val window = laidOutWindow()

        NoObscuredTouchesDialogFragment().onObscuredTouch(window, touch(y = HEIGHT + 10f))
        NoObscuredTouchesDialogFragment().onObscuredTouch(window, touch(x = -10f))

        assertNull(ShadowToast.getLatestToast())
    }

    @Test
    fun `WHEN a touch starts covered by another window THEN the callback reports it and still passes it on`() {
        val delegate = mock(Window.Callback::class.java)
        val reported = mutableListOf<MotionEvent>()
        val callback = ObscuredTouchesCallback(delegate) { reported += it }
        val event = touch()
        doReturn(true).`when`(delegate).dispatchTouchEvent(event)

        assertTrue(callback.dispatchTouchEvent(event))

        assertEquals(listOf(event), reported)
        verify(delegate).dispatchTouchEvent(event)
    }

    @Test
    fun `WHEN a touch is not covered or is not its start THEN the callback only passes it on`() {
        val delegate = mock(Window.Callback::class.java)
        val reported = mutableListOf<MotionEvent>()
        val callback = ObscuredTouchesCallback(delegate) { reported += it }
        val uncovered = touch(flags = 0)
        val coveredMove = touch(action = MotionEvent.ACTION_MOVE)

        callback.dispatchTouchEvent(uncovered)
        callback.dispatchTouchEvent(coveredMove)

        assertTrue(reported.isEmpty())
        verify(delegate).dispatchTouchEvent(uncovered)
        verify(delegate).dispatchTouchEvent(coveredMove)
    }

    private fun startDialog(): Dialog {
        val dialog = Dialog(testContext)
        fragmentWith(dialog).onStart()
        return dialog
    }

    private fun fragmentWith(dialog: Dialog): NoObscuredTouchesDialogFragment {
        val fragment = spy(NoObscuredTouchesDialogFragment())
        doReturn(dialog).`when`(fragment).dialog
        return fragment
    }

    private fun laidOutWindow(): Window {
        val window = Dialog(testContext).window!!
        window.decorView.layout(0, 0, WIDTH, HEIGHT)
        return window
    }

    private fun hidesOverlays(window: Window): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val params = WindowManager.LayoutParams::class.java
        val hideFlag = params.getField("SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS").getInt(null)
        return params.getField("privateFlags").getInt(window.attributes) and hideFlag != 0
    }

    private fun touch(
        x: Float = 10f,
        y: Float = 10f,
        action: Int = MotionEvent.ACTION_DOWN,
        flags: Int = MotionEvent.FLAG_WINDOW_IS_OBSCURED,
    ): MotionEvent {
        val properties = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_FINGER }
        val coords =
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
            }
        return MotionEvent.obtain(
            0L,
            0L,
            action,
            1,
            arrayOf(properties),
            arrayOf(coords),
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            flags,
        )
    }

    private companion object {
        const val WIDTH = 400
        const val HEIGHT = 300
    }
}
