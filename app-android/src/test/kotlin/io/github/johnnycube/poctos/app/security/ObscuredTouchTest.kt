package io.github.johnnycube.poctos.app.security

import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R])
class ObscuredTouchTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var clicks = 0
    private var rejections = 0

    private fun event(action: Int, downTime: Long, flags: Int): MotionEvent {
        val properties = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        val coordinates = MotionEvent.PointerCoords().apply {
            x = 10f
            y = 10f
            pressure = 1f
            size = 1f
        }
        return MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, 1, arrayOf(properties), arrayOf(coordinates),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, flags,
        )
    }

    /** Sends a raw down and up through the view system, the way the platform delivers a real tap with its flags. */
    private fun tap(downFlags: Int, upFlags: Int = downFlags) {
        val root = compose.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val downTime = SystemClock.uptimeMillis()
        compose.runOnUiThread {
            root.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, downTime, downFlags))
            root.dispatchTouchEvent(event(MotionEvent.ACTION_UP, downTime, upFlags))
        }
        compose.waitForIdle()
    }

    private fun showGuardedButton() {
        compose.setContent {
            Box(Modifier.fillMaxSize().rejectObscuredTouches { rejections++ }.clickable { clicks++ })
        }
        compose.waitForIdle()
    }

    @Test
    fun `reads both obscured flags`() {
        assertTrue(event(MotionEvent.ACTION_DOWN, 0, MotionEvent.FLAG_WINDOW_IS_OBSCURED).isObscured())
        assertTrue(event(MotionEvent.ACTION_DOWN, 0, MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED).isObscured())
        assertFalse(event(MotionEvent.ACTION_DOWN, 0, 0).isObscured())
    }

    @Test
    fun `a clean tap clicks`() {
        showGuardedButton()
        tap(downFlags = 0)
        assertEquals(1, clicks)
        assertEquals(0, rejections)
    }

    @Test
    fun `a fully obscured tap is dropped and reported once`() {
        showGuardedButton()
        tap(downFlags = MotionEvent.FLAG_WINDOW_IS_OBSCURED)
        assertEquals(0, clicks)
        assertEquals(1, rejections)
    }

    @Test
    fun `a partially obscured tap is dropped`() {
        showGuardedButton()
        tap(downFlags = MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED)
        assertEquals(0, clicks)
    }

    @Test
    fun `a tap that becomes obscured before release does not click`() {
        showGuardedButton()
        tap(downFlags = 0, upFlags = MotionEvent.FLAG_WINDOW_IS_OBSCURED)
        assertEquals(0, clicks)
        assertEquals(1, rejections)
    }
}
