package io.github.johnnycube.poctos.ui.keys

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which event is which of the app's keys, on the keyboard layouts where `/` is elsewhere. */
@OptIn(InternalComposeUiApi::class)
class AppKeyTest {
    private fun of(key: Key, typed: Int, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false, meta: Boolean = false) =
        AppKey.of(
            KeyEvent(
                key,
                KeyEventType.KeyDown,
                typed,
                isCtrlPressed = ctrl,
                isMetaPressed = meta,
                isAltPressed = alt,
                isShiftPressed = shift,
            ),
        )

    @Test
    fun theCharacterDecidesForTheSlash() {
        assertEquals(AppKey.FILTER, of(Key.Seven, '/'.code, shift = true), "German, Shift and 7")
        assertEquals(AppKey.FILTER, of(Key.NumPadDivide, '/'.code))
        assertNull(of(Key.Slash, '-'.code), "German, the key right of the dot")
        assertEquals(AppKey.FILTER, of(Key.Slash, 0), "a keyboard without characters")
    }

    /** Review L5: Android reports a dead key as its accent with the highest bit set, so as a negative number. */
    @Test
    fun aDeadKeyInTheSlashsPlaceIsNoSlash() = assertNull(of(Key.Slash, Int.MIN_VALUE or '^'.code))

    @Test
    fun withAltOrMetaNoKeyIsTheApps() {
        assertNull(of(Key.Seven, '{'.code, ctrl = true, alt = true), "German, AltGr and 7")
        assertNull(of(Key.Seven, 0, ctrl = true, alt = true))
        assertNull(of(Key.Slash, '/'.code, meta = true), "Android's own overview")
        assertEquals(AppKey.CLUSTER_7, of(Key.Seven, 0, ctrl = true))
    }
}
