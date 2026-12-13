package io.github.johnnycube.poctos.app.clipboard

import io.github.johnnycube.poctos.app.platform.ElapsedRealtimeTimeSource
import io.github.johnnycube.poctos.ui.clipboard.TextCopier
import io.github.johnnycube.poctos.ui.clipboard.pasteSafe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The platform clipboard as [SensitiveClipboard] needs it. Android: [AndroidClipboardPort]. */
interface ClipboardPort {
    /**
     * Replaces the clip with [text]. [marker] goes into the clip's description, so the app can tell its own clip later
     * without reading the content; [sensitive] hides the clip from the clipboard preview and from keyboards.
     */
    fun put(text: CharSequence, sensitive: Boolean, marker: String)

    /** The marker of the current clip, as far as the platform lets the app see it. */
    fun marker(): ClipMarker

    fun clear()
}

sealed interface ClipMarker {
    /**
     * Android 10 and later hide the clipboard from an app whose window has no focus: in the background, behind the
     * device's lock screen, under the biometric prompt. An empty clipboard looks the same.
     */
    data object Unreadable : ClipMarker

    /**
     * [marker] is null for a clip without one: another app's. [sensitive] is the clip's flag; [age] how long ago the app
     * copied it, on a clock that survives the app's process, null for a clip without a copy time.
     */
    data class Readable(val marker: String?, val sensitive: Boolean = false, val age: Duration? = null) : ClipMarker
}

/**
 * Every copy of the app (spec, "Security model"; security review, App lock 4; decision 0003, keyboard and clipboard
 * hygiene). A sensitive copy is flagged so the system hides its preview and keyboards keep it out of their history, and
 * it is taken off the clipboard [clearAfter] later and on every lock ([onLock]), but only while the clipboard still holds
 * that very clip: a later copy, in this app or in another, is never cleared.
 *
 * The app knows its clip by a random marker in the clip's description, kept in memory only; reading the description
 * does not count as reading the clipboard, so Android shows no "pasted" notice for it. Android lets only the app whose
 * window has focus read even that; writing and clearing need no focus. When the time is up or the lock comes while the
 * app cannot read ([ClipMarker.Unreadable]: the user is in another app, the screen is off, the system's prompt is in
 * front), it cannot tell whether the clip is still its own, and clearing blindly could wipe what the user copied
 * elsewhere since. So the clear is due and waits for the window's focus ([onReadable], which the activity calls first
 * thing when its window gets focus, whether the app is locked or not), and then removes the clip if it is still the
 * app's. Until then a sensitive clip stays on the clipboard, flagged.
 *
 * The time is up by [timeSource] (elapsed realtime on Android, which counts deep sleep), not only when the timer fires:
 * Android 14 and newer freeze an app in the background, so its timer may not have run when the window gets focus again,
 * and the timer's delay counts uptime, which stops while the device sleeps. [onReadable] compares the time itself, so
 * the clear runs at that focus, before the late timer, and otherwise starts the timer again with the time left.
 *
 * The marker lives in memory, so a clip outlives a process that is killed or swiped away. The first time a new process
 * can read the clipboard, it adopts a clip that carries the app's marker key and the sensitive flag (only this app writes
 * that key): the clip's copy time, on a clock that survives the process, says how much of its [clearAfter] is left, and
 * it is cleared then, or at once when the time is up.
 *
 * A plain copy (a name, a command) replaces the clip like any other copy and is never cleared.
 *
 * Every copy, plain or sensitive, from a button or from Compose's own copy, loses the control characters a terminal
 * acts on ([pasteSafe]).
 *
 * Call it from the main thread; [scope] runs the timer on it.
 */
class SensitiveClipboard(
    private val port: ClipboardPort,
    private val scope: CoroutineScope,
    /** Elapsed realtime on Android: the 60 seconds count while the app is frozen and while the device sleeps. */
    private val timeSource: TimeSource.WithComparableMarks = ElapsedRealtimeTimeSource,
    private val clearAfter: Duration = CLEAR_AFTER,
    private val newMarker: () -> String = { UUID.randomUUID().toString() },
) : TextCopier {
    /** The marker of the sensitive clip the app put on the clipboard and has not seen replaced, else null. */
    private var pending: String? = null

    /** The time ran out or a lock came while the clipboard could not be read: clear as soon as it can. */
    private var due = false

    /** When the time of [pending] is up, on [timeSource]. */
    private var deadline: ComparableTimeMark? = null

    /** This process has looked for a sensitive clip of an ended one, or has copied, which replaced it anyway. */
    private var orphanChecked = false
    private var timer: Job? = null

    override fun copy(text: String, sensitive: Boolean) {
        val marker = newMarker()
        port.put(pasteSafe(text), sensitive, marker)
        forget()
        orphanChecked = true
        if (sensitive) track(marker, clearAfter)
    }

    /** The app locked: a sensitive clip goes now, or as soon as the clipboard can be read. */
    fun onLock() = clearWhenOurs()

    /**
     * The app's window has focus again, so the clipboard can be read and cleared: a clear that was refused, or whose time
     * ran out while the timer could not run, happens now.
     */
    fun onReadable() {
        if (!orphanChecked) adoptOrphan()
        val deadline = deadline
        when {
            due || deadline?.hasPassedNow() == true -> clearWhenOurs()
            deadline != null -> startTimer(-deadline.elapsedNow())
        }
    }

    private fun adoptOrphan() {
        val current = port.marker() as? ClipMarker.Readable ?: return
        orphanChecked = true
        val marker = current.marker ?: return
        if (!current.sensitive) return
        val age = current.age
        val left = if (age == null || age < Duration.ZERO) Duration.ZERO else clearAfter - age
        if (left > Duration.ZERO) {
            track(marker, left)
        } else {
            pending = marker
            clearWhenOurs()
        }
    }

    private fun track(marker: String, clearIn: Duration) {
        pending = marker
        deadline = timeSource.markNow() + clearIn
        startTimer(clearIn)
    }

    private fun startTimer(clearIn: Duration) {
        timer?.cancel()
        timer = scope.launch {
            delay(clearIn)
            timer = null
            clearWhenOurs()
        }
    }

    private fun clearWhenOurs() {
        val ours = pending ?: return
        when (val current = port.marker()) {
            ClipMarker.Unreadable -> due = true
            is ClipMarker.Readable -> {
                if (current.marker == ours) port.clear()
                forget()
            }
        }
    }

    private fun forget() {
        timer?.cancel()
        timer = null
        pending = null
        deadline = null
        due = false
    }

    companion object {
        /** The spec's 60 seconds. */
        val CLEAR_AFTER: Duration = 60.seconds
    }
}
