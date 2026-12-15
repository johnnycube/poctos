package io.github.johnnycube.poctos.app

import android.os.SystemClock
import android.view.KeyEvent

/**
 * Which key presses are this window's own: a press that did not begin in it does nothing in it, from its first repeat to
 * its release, whatever the key (spec, "Keys and pointer").
 *
 * Android hands a key that is still held to the window that gets the focus next: its repeats, as key downs that count on
 * ([KeyEvent.getRepeatCount]) and keep the time of the press ([KeyEvent.getDownTime]), then its release. Compose does not
 * look at the count, so the first repeat pressed whatever had the focus and the release clicked it: the Enter that
 * confirmed the system's prompt for the write window, held three seconds, closed that window again (the walk of 0.6.0, H3).
 *
 * A press is the window's own from its first key down. That one may never come here: a keyboard app may take it, and after
 * a touch Android itself may take a first arrow key to bring the focus back. So a later part counts too when the key went
 * down after the window got the focus. Some remote keyboards stamp every repeat as if the key went down just then; such a
 * repeat says nothing of when the press began and counts only after its first key down. A lost focus ends every press, as its
 * release goes elsewhere; a second gain ends none.
 *
 * `MainActivity` asks before it hands a key to anything. What never is a key event of the window is not judged: the
 * actions of TalkBack and Switch Access, the text of a keyboard app, and the keys Android keeps for itself, Back among them.
 */
internal class OwnPresses(private val now: () -> Long = SystemClock::uptimeMillis) {
    private data class Press(val device: Int, val key: Int)

    private val begun = mutableSetOf<Press>()

    /** Since when the window has the focus, on the clock of the key events; null without it. */
    private var focusedSince: Long? = null

    fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) begun.clear()
        focusedSince = if (hasFocus) now() else null
    }

    /** Whether [event] belongs to a press of this window. The window drops every other one. */
    fun owns(event: KeyEvent): Boolean {
        val press = Press(event.deviceId, event.keyCode)
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> (event.repeatCount == 0 && begun.add(press)) || press in begun ||
                (event.eventTime > event.downTime && beganHere(event))
            // Android ends a press whose window lost the focus with a canceled release, which can come after the loss. It
            // must arrive: the button that holds the press lets go of it. Alone it does nothing.
            KeyEvent.ACTION_UP -> begun.remove(press) || event.isCanceled || beganHere(event)
            else -> true
        }
    }

    private fun beganHere(event: KeyEvent): Boolean = focusedSince?.let { event.downTime > it } == true
}
