package io.github.johnnycube.poctos.ui.activity

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.johnnycube.poctos.ui.theme.PoctosTheme

/** Test tag of every [ActivityBar]; its semantics exist only while the bar is shown. */
const val ACTIVITY_BAR_TAG: String = "activity-bar"

/** Height the bar draws in. Thin enough to sit on a header's hairline, thick enough to see in sunlight. */
val ActivityBarHeight: Dp = 2.dp

/**
 * True while [active] should be visible to people, by the rule of [ActivityTiming]: only after
 * [ActivityTiming.showAfter] of continuous activity, then for at least [ActivityTiming.minimumShown]. A fast answer
 * therefore shows nothing at all.
 *
 * Compute it once per pane and hand it to the bar, the skeleton and the button progress of that pane, so they appear
 * and leave together. The clock is the frame clock, which Compose tests drive and the platform pauses in the background.
 */
@Composable
fun rememberActivityShown(active: Boolean): Boolean {
    val timing = LocalActivityTiming.current
    if (timing.immediate) return active
    val gate = remember(timing) { ActivityGate(timing) }
    var phase by remember { mutableStateOf<ActivityPhase>(ActivityPhase.Idle) }
    LaunchedEffect(active, gate) {
        var now = withFrameMillis { it }
        phase = gate.next(phase, active, now)
        while (true) {
            val wake = gate.wakeAt(phase) ?: break
            while (now < wake) now = withFrameMillis { it }
            phase = gate.next(phase, active, now)
        }
    }
    return phase.visible
}

/**
 * The thin indeterminate bar that says a pane does something or waits for something: a first sync, a relist after a
 * scope switch, a reconnect, a one-shot request. It is an overlay: it takes no height in the layout and draws
 * [ActivityBarHeight] downward from where it is placed, in front of its siblings, so showing or hiding it never moves
 * anything. Place it right before a header's divider, and it runs on the hairline.
 *
 * [active] is the raw state ("a request runs"); [shown] is the gated one, see [rememberActivityShown]. Pass the pane's
 * own [shown] when skeletons or button progress appear with the bar. It fades in and out, in the accent colour, which no
 * status uses, so it never reads as health.
 *
 * Screen readers get an indeterminate progress node with [description] ("Loading pods in shop", "Reconnecting to lab"),
 * announced politely once when it appears and never focused. Pass null when another element on screen (a skeleton)
 * already carries the description, so it is not read twice, and [announced] false for what the user did not ask for, such
 * as a refresh every 30 seconds: that bar is seen and can be found, and interrupts nobody.
 *
 * With animations off on the device the bar does not move; it draws a static centred segment that still says busy.
 */
@Composable
fun ActivityBar(
    active: Boolean,
    description: String?,
    modifier: Modifier = Modifier,
    shown: Boolean = rememberActivityShown(active),
    announced: Boolean = true,
) {
    val timing = LocalActivityTiming.current
    val alpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(timing.fade.inWholeMilliseconds.toInt()),
        label = "activity-bar",
    )
    val frames = rememberActivityPhase(running = shown || alpha > 0f, periodMillis = ActivityFrames.BAR_PERIOD_MILLIS)
    val accent = PoctosTheme.colors.accent
    val currentDescription by rememberUpdatedState(description)
    Box(
        modifier
            .fillMaxWidth()
            .zIndex(1f)
            .layout { measurable, constraints ->
                val height = ActivityBarHeight.roundToPx()
                val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                // Zero height in the layout: the bar never pushes content, it is drawn over it.
                layout(placeable.width, 0) { placeable.place(0, 0) }
            }
            .then(
                if (shown) {
                    Modifier.testTag(ACTIVITY_BAR_TAG).semantics {
                        currentDescription?.let {
                            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                            contentDescription = it
                            if (announced) liveRegion = LiveRegionMode.Polite
                        }
                    }
                } else {
                    Modifier
                },
            )
            .drawBehind {
                if (alpha <= 0f) return@drawBehind
                drawRect(accent.copy(alpha = TRACK_ALPHA * alpha))
                val segment = if (frames.static) ActivityFrames.STATIC_BAR else ActivityFrames.barSegment(frames.phase)
                val start = segment.start.coerceIn(0f, 1f) * size.width
                val end = segment.endInclusive.coerceIn(0f, 1f) * size.width
                if (end > start) drawRect(accent.copy(alpha = alpha), Offset(start, 0f), Size(end - start, size.height))
            },
    )
}

/** The track under the moving segment: on a hairline it tints the line, on bare surface it marks where the bar runs. */
private const val TRACK_ALPHA = 0.22f
