package io.github.johnnycube.poctos.ui.write

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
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
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.write_hold_hint
import io.github.johnnycube.poctos.ui.resources.write_hold_running
import io.github.johnnycube.poctos.ui.text.UntrustedString
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Hold to confirm, as in pock8s: the button fills while it is held and confirms after [holdFor]; letting go earlier
 * empties it and confirms nothing. A tap never confirms.
 *
 * The hold is timed with `delay`, never with the fill: an animation runs at the device's animator duration scale, and
 * with animations off it ends at once. The fill only shows the time. While a hold runs, the button says so in a polite
 * live region ("Keep holding, 1 second"), so a screen reader or a keyboard user hears the countdown start.
 *
 * A screen reader cannot hold. Its long press (TalkBack: double tap and hold) is the same deliberate gesture and
 * confirms through the semantics action; a plain double tap does not. A keyboard holds Enter, Space or the D-pad centre
 * for the same time; focus that moves on mid-hold ends the hold. [label] names the outcome, for example "Reboot
 * talos-worker-2". It carries a hostname from the cluster, so it is drawn and spoken as untrusted text: a direction
 * override in the name is shown as its code point, on the button and to a screen reader alike.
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
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val confirm = rememberUpdatedState(onConfirmed)
    val hold = remember { HoldState() }
    val timeout = rememberUpdatedState(holdFor)
    var holding by remember { mutableStateOf(false) }

    fun press() {
        if (hold.job?.isActive == true) return
        holding = true
        hold.job = scope.launch {
            progress.snapTo(0f)
            val filling = launch { progress.animateTo(1f, tween(timeout.value.inWholeMilliseconds.toInt(), easing = LinearEasing)) }
            delay(timeout.value)
            filling.cancel()
            holding = false
            confirm.value()
        }
    }

    fun release() {
        val run = hold.job ?: return
        hold.job = null
        holding = false
        if (run.isActive) {
            run.cancel()
            scope.launch { progress.animateTo(0f, tween(RELEASE_MILLIS)) }
        } else {
            scope.launch { progress.snapTo(0f) }
        }
    }

    val hint = stringResource(Res.string.write_hold_hint)
    val running = stringResource(Res.string.write_hold_running, holdFor.inWholeSeconds.toInt().coerceAtLeast(1))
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
                stateDescription = if (holding) running else hint
                liveRegion = LiveRegionMode.Polite
                onLongClick(spoken) {
                    confirm.value()
                    true
                }
            }
            .onKeyEvent { event ->
                if (event.key !in HOLD_KEYS) return@onKeyEvent false
                when (event.type) {
                    // A held key repeats its key down; press() ignores the repeats while the hold runs.
                    KeyEventType.KeyDown -> press()
                    KeyEventType.KeyUp -> release()
                }
                true
            }
            .onFocusChanged { if (!it.isFocused) release() }
            .focusable()
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        press()
                        tryAwaitRelease()
                        release()
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxHeight().fillMaxWidth(progress.value).background(fill)) }
        val ink = if (progress.value > 0.5f) onFill else colors.text
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            UntrustedText(untrusted, style = MaterialTheme.typography.labelLarge.copy(textAlign = TextAlign.Center), color = ink, maxLines = 2)
            Text(
                if (holding) running else hint,
                style = MaterialTheme.typography.labelSmall,
                color = if (progress.value > 0.5f) onFill else colors.textMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** One second (owner decision 2): long enough that it is never an accident, short enough to not be a nuisance. */
val HOLD_TO_CONFIRM: Duration = 1.seconds

/** The running hold, shared by the touch and the key path. Not state: nothing draws from it. */
private class HoldState {
    var job: Job? = null
}

private val HOLD_KEYS = setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter)

private const val RELEASE_MILLIS = 150

/** A button's label stays a label: an action and a hostname, with the count of what was cut beyond this. */
const val MAX_ACTION_LABEL: Int = 72
