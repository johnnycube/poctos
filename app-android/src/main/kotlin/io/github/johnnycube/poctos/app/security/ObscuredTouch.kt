package io.github.johnnycube.poctos.app.security

import android.view.MotionEvent
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Flags the platform sets when another app's window covered all or part of this window during the touch. */
private const val OBSCURED_FLAGS = MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED

/** True when another window was drawn over the touched window, the signature of a tapjacking attempt. */
fun MotionEvent.isObscured(): Boolean = flags and OBSCURED_FLAGS != 0

/**
 * Drops every touch on this element and its children while another app's window covers the screen, and reports it
 * through [onRejected] so the UI can say why nothing happened (for example "Another app is drawing over poctos").
 *
 * Use it on controls whose tap changes something or reveals something: unlock, open write window, confirm delete,
 * reveal Secret, approve a descriptor. It is not applied app-wide on purpose: screen dimmers and accessibility
 * overlays set the same flags and would make the whole app unusable, while for these few controls a refused tap is
 * the safe answer. On API 31 and newer [SecureWindowPolicy] already hides overlays of other apps; this modifier is
 * the defence for API 30 and for overlays the platform still lets through.
 *
 * The check runs in the initial pass, before any child sees the event, and consumes it, so `clickable`,
 * `combinedClickable` and gesture detectors below treat the gesture as taken. A gesture that becomes obscured
 * halfway loses its up event and does not click.
 *
 * Lives in app-android until the first feature needs it; then it moves to the androidMain source set of `ui-kit`
 * with a no-op actual on the other platforms.
 */
fun Modifier.rejectObscuredTouches(onRejected: () -> Unit = {}): Modifier =
    pointerInput(onRejected) {
        awaitPointerEventScope {
            var reported = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.motionEvent?.isObscured() == true) {
                    event.changes.forEach { it.consume() }
                    // One report per gesture, not one per move event.
                    if (!reported) {
                        reported = true
                        onRejected()
                    }
                }
                if (event.changes.none { it.pressed }) reported = false
            }
        }
    }
