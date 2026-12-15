package io.github.johnnycube.poctos.app

import android.os.Build
import android.view.KeyEvent
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The rule alone; `WholeAppKeysTest` holds it on the app's window. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class OwnPressesTest {
    private var now = 1_000L
    private val presses = OwnPresses { now }

    /** [at] is when the key went down; a repeat comes after Android's first delay and then every 50 ms. */
    private fun down(key: Int, at: Long, repeat: Int = 0, device: Int = 1, time: Long = if (repeat == 0) at else at + 350 + 50L * repeat) =
        presses.owns(event(KeyEvent.ACTION_DOWN, key, at, time, repeat, device))

    private fun up(key: Int, at: Long, flags: Int = 0, device: Int = 1) =
        presses.owns(event(KeyEvent.ACTION_UP, key, at, at + 2_000, 0, device, flags))

    private fun event(action: Int, key: Int, at: Long, time: Long, repeat: Int, device: Int, flags: Int = 0) =
        KeyEvent(at, time, action, key, repeat, 0, device, 0, flags)

    private fun focusAt(time: Long) {
        now = time
        presses.onWindowFocusChanged(true)
    }

    private fun loseFocusAt(time: Long) {
        now = time
        presses.onWindowFocusChanged(false)
    }

    @Test
    fun `a press from another window is dropped from its first repeat to its release, whatever the key`() {
        focusAt(2_000)
        for (key in listOf(ENTER, KeyEvent.KEYCODE_SPACE, TAB, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_CTRL_LEFT)) {
            assertFalse(down(key, at = 1_500, repeat = 12))
            assertFalse(down(key, at = 1_500, repeat = 13))
            assertFalse(up(key, at = 1_500))
            assertTrue(down(key, at = 2_100), "the next press is the window's own")
            assertTrue(up(key, at = 2_100))
        }
        assertFalse(up(ENTER, at = 1_900), "let go before its first repeat here")
        assertFalse(down(ENTER, at = 2_000, repeat = 1), "in doubt not the window's own")
    }

    @Test
    fun `a press that began here repeats and ends here`() {
        focusAt(2_000)
        assertTrue(down(ENTER, at = 2_100))
        assertTrue(down(ENTER, at = 2_100, repeat = 1))
        assertTrue(up(ENTER, at = 2_100))
    }

    /** The callback of the focus comes a little after the focus: a key pressed in between is the window's own. */
    @Test
    fun `a first key down is never dropped`() {
        assertTrue(down(ENTER, at = 900))
        focusAt(2_000)
        assertTrue(down(TAB, at = 1_990))
        assertTrue(down(TAB, at = 1_990, repeat = 1))
        assertTrue(up(TAB, at = 1_990))
    }

    /** A keyboard app took the first key down, or Android did to leave the touch mode: the rest is still the window's own. */
    @Test
    fun `a press whose first key down went elsewhere counts by its time`() {
        focusAt(2_000)
        assertTrue(down(KeyEvent.KEYCODE_DPAD_DOWN, at = 2_100, repeat = 1))
        assertTrue(up(KeyEvent.KEYCODE_DPAD_DOWN, at = 2_100))
    }

    /** Review L1: some remote keyboards stamp every repeat as a press of its own, which says nothing of when it began. */
    @Test
    fun `a repeat that claims to be its own press does not count by its time`() {
        focusAt(2_000)
        assertFalse(down(ENTER, at = 2_100, repeat = 5, time = 2_100))
        assertFalse(down(ENTER, at = 2_150, repeat = 6, time = 2_150))
        assertTrue(down(ENTER, at = 2_200))
        assertTrue(down(ENTER, at = 2_250, repeat = 1, time = 2_250), "of a press seen here")
        assertTrue(up(ENTER, at = 2_250))
    }

    /** Review L2. Android may hand a loss and a gain on as one gain; only a loss ends what began here. */
    @Test
    fun `a second gain of the focus ends no press`() {
        focusAt(2_000)
        assertTrue(down(ENTER, at = 2_100))
        focusAt(2_500)
        assertTrue(down(ENTER, at = 2_100, repeat = 1))
        assertTrue(up(ENTER, at = 2_100))
        assertFalse(down(TAB, at = 2_300, repeat = 1), "held since before the second gain")
    }

    @Test
    fun `a lost focus ends a press, and only its canceled release still arrives`() {
        focusAt(2_000)
        assertTrue(down(ENTER, at = 2_100))
        loseFocusAt(2_500)
        assertTrue(up(ENTER, at = 2_100, flags = KeyEvent.FLAG_CANCELED))
        assertFalse(down(ENTER, at = 2_100, repeat = 7))
        focusAt(3_000)
        assertFalse(down(ENTER, at = 2_100, repeat = 8))
        assertFalse(up(ENTER, at = 2_100))
    }

    /** Should the canceled release never come, the press is over all the same. */
    @Test
    fun `a press does not go on after the focus was away`() {
        focusAt(2_000)
        assertTrue(down(ENTER, at = 2_100))
        loseFocusAt(2_500)
        focusAt(3_000)
        assertFalse(down(ENTER, at = 2_100, repeat = 8))
        assertFalse(up(ENTER, at = 2_100))
    }

    @Test
    fun `two keys at once are judged each for itself`() {
        focusAt(2_000)
        assertTrue(down(TAB, at = 2_100))
        assertFalse(down(ENTER, at = 1_500, repeat = 30))
        assertTrue(down(TAB, at = 2_100, repeat = 1))
        assertFalse(up(ENTER, at = 1_500))
        assertTrue(up(TAB, at = 2_100))

        assertTrue(down(ENTER, at = 2_200, device = 2))
        assertFalse(down(ENTER, at = 1_500, repeat = 31), "the same key of another keyboard")
        assertTrue(up(ENTER, at = 2_200, device = 2))
    }

    private companion object {
        const val ENTER = KeyEvent.KEYCODE_ENTER
        const val TAB = KeyEvent.KEYCODE_TAB
    }
}
