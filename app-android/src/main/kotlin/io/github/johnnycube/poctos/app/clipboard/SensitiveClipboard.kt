package io.github.johnnycube.poctos.app.clipboard

import io.github.johnnycube.poctos.app.platform.ElapsedRealtimeTimeSource
import io.github.johnnycube.poctos.ui.clipboard.TextCopier
import io.github.johnnycube.poctos.ui.clipboard.pasteSafe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
     * without reading the content; [sensitive] flags the clip: Android hides it from the clipboard preview, and keyboards are
     * asked to keep it out of their history. False when the platform refused the clip (too large for its transaction): the
     * clipboard is as it was. The same as pock8s's.
     */
    fun put(text: CharSequence, sensitive: Boolean, marker: String): Boolean

    /** The marker of the current clip, as far as the platform lets the app see it. */
    fun marker(): ClipMarker

    /** Clears the clipboard after the app read its marker, or while it can see the clip is its own. */
    fun clear()

    /**
     * Clears the clipboard without reading it first, as Android allows without focus. Only [SensitiveClipboard]'s
     * screen-off rule calls it: when the app knows the clip is still its own although it cannot read it now.
     */
    fun clearUnseen()

    /** Calls [listener] on the main thread each time the clip changes, here or in another app. */
    fun onChanged(listener: () -> Unit) = Unit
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
 * hygiene). A sensitive copy is flagged so the system hides its preview and keyboards that honour the flag keep it out of
 * their history, and it is taken off the clipboard [clearAfter] later and on every lock ([onLock]), but only while the
 * clipboard still holds that very clip: a later copy, in this app or in another, is never cleared.
 *
 * The app knows its clip by a random marker in the clip's description, kept in memory only; reading the description
 * does not count as reading the clipboard, so Android shows no "pasted" notice for it. Android lets only the app whose
 * window has focus read even that; writing and clearing need no focus. When the time is up or the lock comes while the
 * app cannot read ([ClipMarker.Unreadable]: the user is in another app, the screen is off, the system's prompt is in
 * front), it cannot tell whether the clip is still its own, and clearing blindly could wipe what the user copied
 * elsewhere since. So the clear is due and waits for the window's focus ([onReadable], which the activity calls first
 * thing when its window gets focus, whether the app is locked or not), and then removes the clip if it is still the
 * app's; the lock screen asks for its prompt only once the window has had that focus, and the prompt's close tries a
 * due clear again ([retryDueClear]). Until then a sensitive clip stays on the clipboard, flagged.
 *
 * One case is known without a read: the screen went off while the app's window had focus. While the window has focus,
 * Android tells the app of every change of the clipboard ([ClipboardPort.onChanged], which needs focus too), and a change
 * by another app makes the app forget its clip. So the clip is known to be the app's ([knownOurs]) from a copy or a
 * read that saw the marker with focus, until the window loses focus while the device is interactive (another window,
 * the notification shade or the system's prompt came in front, beside the app in split screen too, and could have
 * copied unseen), or the app goes to the background ([onBackground]), whichever is first. A focus lost while the device
 * is not interactive is the screen going off: Android stops being interactive before the keyguard takes the focus.
 * Then, and at the screen-off broadcast ([onScreenOff]), at the lock and when the time is up, the clip is cleared
 * without a read ([ClipboardPort.clearUnseen]) if it is known to be the app's and the device is still not interactive
 * ([interactive]); once the screen is on again, another app may be in front, so the clear waits for the focus as
 * before. If poctos was not in front when the screen went off, nothing is known and the clear waits too.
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
    /** Whether the device is interactive (the screen is on); `PowerManager.isInteractive` on Android. */
    private val interactive: () -> Boolean = { true },
    private val clearAfter: Duration = CLEAR_AFTER,
    private val newMarker: () -> String = { UUID.randomUUID().toString() },
) : TextCopier {
    /** The marker of the sensitive clip the app put on the clipboard and has not seen replaced, else null. */
    private var pending: String? = null

    /** The time ran out or a lock came while the clipboard could not be read: clear as soon as it can. */
    private var due = false

    /** When the time of [pending] is up, on [timeSource]. */
    private var deadline: ComparableTimeMark? = null

    /** The app's window has focus, as the activity last said. */
    private var focused = false

    /** [pending] is still the clip: no window but the app's had focus with the device interactive since it was seen. */
    private var knownOurs = false

    /** Whether the clip is known to be the app's: for the wiring test of [onBackground], which has no other trace. */
    internal val claimed: Boolean get() = knownOurs

    /** This process has looked for a sensitive clip of an ended one, or has copied, which replaced it anyway. */
    private var orphanChecked = false
    private var timer: Job? = null

    /** A sensitive copy of this process is on the clipboard as far as the app knows, and no lock came since. */
    private val held = MutableStateFlow(false)

    override val sensitiveCopyHeld: StateFlow<Boolean> = held.asStateFlow()

    init {
        // Android tells only an app with focus, which can read the marker: another app's clip ends the app's claim.
        port.onChanged {
            val current = port.marker()
            if (pending != null && current is ClipMarker.Readable && current.marker != pending) forget()
        }
    }

    /**
     * The app went to the background (`ProcessLifecycleOwner`'s stop, registered by the application). The window has no
     * focus now, whether or not [onFocusLost] came (a window that went away, a main thread that was busy), so the clip
     * is no longer known to be the app's. A screen going off with the app in front cleared it already: the focus loss
     * and the broadcast come before the stop, which Android reports 700 ms after the last activity stopped.
     */
    fun onBackground() {
        focused = false
        knownOurs = false
    }

    /**
     * False when the platform refused the clip. The clipboard is as it was then, so an earlier sensitive copy is still on
     * it and keeps its clear.
     */
    override fun copy(text: String, sensitive: Boolean): Boolean {
        val marker = newMarker()
        if (!port.put(pasteSafe(text), sensitive, marker)) return false
        forget()
        orphanChecked = true
        if (sensitive) {
            track(marker, clearAfter)
            knownOurs = focused
            held.value = true
        }
        return true
    }

    /**
     * The app locked: a sensitive clip goes now, or as soon as the clipboard can be read. Either way the notice of the
     * copy has said its last ([sensitiveCopyHeld] false).
     */
    fun onLock() {
        clearWhenOurs()
        held.value = false
    }

    /**
     * The app's window has focus again, so the clipboard can be read and cleared: a clear that was refused, or whose time
     * ran out while the timer could not run, happens now.
     */
    fun onReadable() {
        focused = true
        if (!orphanChecked) adoptOrphan()
        when (val current = port.marker()) {
            is ClipMarker.Readable -> {
                if (pending != null && current.marker != pending) forget() else knownOurs = pending != null
            }
            ClipMarker.Unreadable -> knownOurs = false
        }
        val deadline = deadline
        when {
            due || deadline?.hasPassedNow() == true -> clearWhenOurs()
            deadline != null -> startTimer(-deadline.elapsedNow())
        }
    }

    /**
     * Another readable moment the window's focus callback may not report: the unlock prompt closed, whatever its outcome.
     * Android hands a window's focus to the app's main thread as a message, and a gain followed quickly by a loss (the
     * prompt taking the focus while the main thread, just unfrozen, was busy) reaches it as the loss alone, so [onReadable]
     * never ran (pock8s's third device walk, S9). A due clear is tried here again, also one whose time ran out while the
     * app was frozen and no timer said so: it reads first and clears only the app's own clip; a read Android still
     * refuses (the prompt was left with Home, another app is in front) keeps it due for the next focus. Never a clear
     * without a read.
     */
    fun retryDueClear() {
        val ours = pending ?: return
        if (!due && deadline?.hasPassedNow() != true) return
        when (val current = port.marker()) {
            ClipMarker.Unreadable -> due = true
            is ClipMarker.Readable -> {
                if (current.marker == ours) port.clear()
                forget()
            }
        }
    }

    /**
     * The app's window lost focus. With the device interactive another window is in front and may copy unseen; with
     * the device not interactive the screen is going off, and the clip goes now.
     */
    fun onFocusLost() {
        focused = false
        if (interactive()) knownOurs = false else clearWhenOurs()
    }

    /** The screen went off (the broadcast). A broadcast held while the app was frozen arrives with the screen on: ignored. */
    fun onScreenOff() {
        if (!interactive()) clearWhenOurs()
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
            ClipMarker.Unreadable -> if (knownOurs && !interactive()) {
                port.clearUnseen()
                forget()
            } else {
                due = true
            }
            is ClipMarker.Readable -> {
                if (current.marker == ours) port.clear()
                forget()
            }
        }
    }

    private fun forget() {
        held.value = false
        timer?.cancel()
        timer = null
        pending = null
        deadline = null
        due = false
        knownOurs = false
    }

    companion object {
        /** The spec's 60 seconds. */
        val CLEAR_AFTER: Duration = 60.seconds
    }
}
