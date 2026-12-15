package io.github.johnnycube.poctos.ui.write

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.input.hoverTint
import io.github.johnnycube.poctos.ui.keys.LocalScreenKeys
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.write_hold_hint
import io.github.johnnycube.poctos.ui.resources.write_hold_ready
import io.github.johnnycube.poctos.ui.resources.write_hold_running
import io.github.johnnycube.poctos.ui.text.UntrustedString
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Hold to confirm: the button fills while it is held for [holdFor], then says "Let go to confirm", and the release
 * confirms. A tap never does, and letting go earlier empties the button and confirms nothing.
 *
 * Only the release confirms, and only by the times the platform stamped on the press and on the release: a busy phone
 * hands a release over late, and a timer that confirmed would be ahead of it (the walk of 0.6.0: Enter let go after
 * 0.922 s, and the reboot went out). The timer here fills the button and changes its words, nothing else. Without a time
 * on either, or with the release before the press, nothing is confirmed.
 *
 * Every other end confirms nothing, after the second too: a release the platform canceled, a lost focus of the window or
 * the button, a finger that left the button or began to scroll, a second finger, another key, a lock, another [label], and
 * a button that is gone. The press has to start over then.
 *
 * Each step is said in a polite live region. A screen reader cannot hold. Its long press (TalkBack: double tap and hold)
 * is the same deliberate gesture and confirms through the semantics action; it ends a hold by touch that came with it, so
 * one gesture confirms once. A plain double tap does not confirm. A keyboard holds Enter, Space or the D-pad centre; its
 * key times come from [ScreenKeys]. [label] names the outcome, for example "Reboot talos-worker-2". It carries a hostname
 * from the cluster, so it is drawn and spoken as untrusted text: a direction override in the name is shown as its code
 * point, on the button and to a screen reader alike.
 */
@Composable
fun HoldToConfirmButton(
    label: String,
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
    holdFor: Duration = HOLD_TO_CONFIRM,
) {
    val colors = PoctosTheme.colors
    val fill = colors.status(HealthState.FAILED)
    val onFill = colors.onFailed
    val scope = rememberCoroutineScope()
    val keys = LocalScreenKeys.current
    val window = LocalWindowInfo.current
    val surroundings = rememberUpdatedState(Surroundings(label, holdFor, keys, window, onConfirmed))
    val hold = remember { Hold(scope) { surroundings.value } }
    // What ended a hold elsewhere also empties the button; the release does not wait for this, see Hold.release.
    LaunchedEffect(label, keys?.disturbances, window.isWindowFocused) { hold.endIfDisturbed() }

    val hint = stringResource(Res.string.write_hold_hint)
    val running = stringResource(Res.string.write_hold_running, holdFor.inWholeSeconds.toInt().coerceAtLeast(1))
    val ready = stringResource(Res.string.write_hold_ready)
    val words = when (hold.phase) {
        HoldPhase.IDLE -> hint
        HoldPhase.RUNNING -> running
        HoldPhase.READY -> ready
    }
    val shape = PoctosShapes.control
    val untrusted = remember(label) { UntrustedString.of(label, maxLength = MAX_ACTION_LABEL) }
    val spoken = untrusted.visibleText
    Box(
        modifier
            .defaultMinSize(minHeight = Dimensions.MinTouchTarget, minWidth = 120.dp)
            .focusRing(colors.accent, shape)
            .clip(shape)
            .border(BorderStroke(1.dp, fill), shape)
            .hoverTint()
            .semantics {
                role = Role.Button
                contentDescription = spoken
                stateDescription = words
                liveRegion = LiveRegionMode.Polite
                onLongClick(spoken) {
                    hold.end()
                    surroundings.value.confirm()
                    true
                }
            }
            .onKeyEvent { hold.onKey(it) }
            .onFocusChanged { if (!it.isFocused) hold.end() }
            .focusable()
            .pointerInput(hold) { holdByTouch(hold) },
        contentAlignment = Alignment.CenterStart,
    ) {
        val progress = hold.progress.value
        Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(fill)) }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            UntrustedText(
                untrusted,
                style = MaterialTheme.typography.labelLarge.copy(textAlign = TextAlign.Center),
                color = if (progress > 0.5f) onFill else colors.text,
                maxLines = 2,
            )
            // Room for every step's words from the start: the button must not shrink from under the finger that holds it.
            Box(contentAlignment = Alignment.Center) {
                listOf(hint, running, ready).forEach { step ->
                    val shown = step == words
                    Text(
                        step,
                        if (shown) Modifier else Modifier.alpha(0f).clearAndSetSemantics {},
                        style = MaterialTheme.typography.labelSmall,
                        color = if (progress > 0.5f) onFill else colors.textMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** One second (owner decision 2): long enough that it is never an accident, short enough to not be a nuisance. */
val HOLD_TO_CONFIRM: Duration = 1.seconds

private enum class HoldPhase { IDLE, RUNNING, READY }

/** What a hold is measured against, as it is now. */
private class Surroundings(val label: String, val holdFor: Duration, val keys: ScreenKeys?, val window: WindowInfo, val confirm: () -> Unit)

/** One press at a time, by a key or by a finger. */
private class Hold(private val scope: CoroutineScope, private val now: () -> Surroundings) {
    /** [by] is the key or the finger. [at] is the platform's time of the first event this button saw of it. */
    private class Press(val by: Any, val at: Long?, val label: String, val disturbances: Int?)

    private var press: Press? = null
    private var timer: Job? = null
    val progress = Animatable(0f)
    var phase by mutableStateOf(HoldPhase.IDLE)
        private set

    fun begin(by: Any, at: Long?) {
        // A finger on a button held by a key, or the other way round: neither is a clear act.
        if (press != null) return end()
        val around = now()
        // It could send nothing, and the button must not ask to let go for nothing.
        val others = (around.keys?.fingers ?: 0) - if (by is PointerId) 1 else 0
        if (others > 0 || !around.window.isWindowFocused) return
        press = Press(by, at, around.label, around.keys?.disturbances)
        phase = HoldPhase.RUNNING
        timer = scope.launch {
            progress.snapTo(0f)
            val filling = launch { progress.animateTo(1f, tween(around.holdFor.inWholeMilliseconds.toInt(), easing = LinearEasing)) }
            // Not the fill: with the device's animations off it ends at once.
            delay(around.holdFor)
            filling.cancel()
            progress.snapTo(1f)
            phase = HoldPhase.READY
        }
    }

    /** The plain release of [by], let go at [at]: the only thing that confirms. */
    fun release(by: Any, at: Long?) {
        val begun = press?.takeIf { it.by == by } ?: return
        val around = now()
        val whole = begun.at != null && at != null && at - begun.at >= around.holdFor.inWholeMilliseconds
        val confirms = whole && !begun.disturbed(around) && around.window.isWindowFocused && around.keys?.isUnlocked != false
        end()
        if (confirms) around.confirm()
    }

    /** Ends the hold, if [by] holds it, without confirming. */
    fun end(by: Any? = press?.by) {
        if (press == null || press?.by != by) return
        press = null
        timer?.cancel()
        phase = HoldPhase.IDLE
        timer = scope.launch { progress.animateTo(0f, tween(RELEASE_MILLIS)) }
    }

    fun endIfDisturbed() {
        val around = now()
        if (press?.disturbed(around) == true || !around.window.isWindowFocused) end()
    }

    private fun Press.disturbed(around: Surroundings) = label != around.label || disturbances != around.keys?.disturbances

    fun onKey(event: KeyEvent): Boolean {
        val down = event.type == KeyEventType.KeyDown
        if (event.key !in HOLD_KEYS) {
            if (down) end()
            return false
        }
        val keys = now().keys
        when {
            // The repeats of a held key: of this hold, of one that ended, or of a press that began on another control.
            down -> if (press?.by != event.key && keys?.inRepeat != true) begin(event.key, keys?.timeOf(event))
            event.type != KeyEventType.KeyUp -> Unit
            keys?.takenAway(event) == true -> end()
            else -> release(event.key, keys?.timeOf(event))
        }
        return true
    }
}

private suspend fun PointerInputScope.holdByTouch(hold: Hold) = awaitEachGesture {
    val down = awaitFirstDown()
    if (otherMouseButton(down)) return@awaitEachGesture
    down.consume()
    hold.begin(down.id, down.uptimeMillis)
    try {
        val up = awaitPlainUp(down.id) ?: return@awaitEachGesture
        up.consume()
        hold.release(down.id, up.uptimeMillis)
    } finally {
        hold.end(down.id)
    }
}

/** The finger lifted from the button it never left, or null when anything else ended the touch. `KeyHost` sees a second finger. */
private suspend fun AwaitPointerEventScope.awaitPlainUp(finger: PointerId): PointerInputChange? {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == finger }
        if (change == null || leftTheButton(change) || otherMouseButton(change)) return null
        if (change.changedToUp()) return change
        // Consumed: a scroll took it, or the platform canceled it, which Compose reports as a consumed release.
        if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) return null
    }
}

/** A mouse holds with its primary button alone; a finger and a stylus have none. */
private fun AwaitPointerEventScope.otherMouseButton(change: PointerInputChange): Boolean =
    change.type == PointerType.Mouse && change.pressed && currentEvent.buttons.run { !isPrimaryPressed || isSecondaryPressed || isTertiaryPressed }

/** A busy phone hands several moves over as one, so the places between count too. */
private fun AwaitPointerEventScope.leftTheButton(change: PointerInputChange): Boolean {
    val padding = extendedTouchPadding
    return change.isOutOfBounds(size, padding) || change.historical.any { between ->
        val place = between.position
        place.x < -padding.width || place.x > size.width + padding.width || place.y < -padding.height || place.y > size.height + padding.height
    }
}

private val HOLD_KEYS = setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter)

private const val RELEASE_MILLIS = 150

/** A button's label stays a label: an action and a hostname, with the count of what was cut beyond this. */
const val MAX_ACTION_LABEL: Int = 72
