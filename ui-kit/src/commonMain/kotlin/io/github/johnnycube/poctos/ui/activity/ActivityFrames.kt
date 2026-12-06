package io.github.johnnycube.poctos.ui.activity

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos

/**
 * The geometry of every activity animation as pure functions of a phase in `[0, 1)`, so a frame is a value: tests check
 * that each frame is visible, screenshots pin one ([ActivityTiming.stillFrame]), and reduced motion picks a static one.
 */
object ActivityFrames {
    /** One sweep of the bar. Calm, not urgent: a busy cluster is waited for, not raced. */
    const val BAR_PERIOD_MILLIS: Long = 1_800

    /** One turn of the spinner. */
    const val SPINNER_PERIOD_MILLIS: Long = 1_100

    /** The frame screenshots show: the bar's segment from about a seventh to two thirds of the width. */
    const val STILL_FRAME: Float = 0.3f

    /**
     * The moving segment of the bar as fractions of its width, `start` to `end`. The head enters fast and slows towards
     * the right edge, the tail starts slow and speeds out after it: a comet that stretches to about half the width and
     * contracts again. It is visible in almost every frame, never fills the bar, and has no resting place anyone could
     * take for a percentage.
     */
    fun barSegment(phase: Float): ClosedFloatingPointRange<Float> {
        val t = phase.mod(1f)
        return FastOutLinearInEasing.transform(t)..LinearOutSlowInEasing.transform(t)
    }

    /**
     * The static segment when animations are off (Android "Remove animations", animator scale 0): centred, so it says
     * "working" and cannot be read as "40 percent done".
     */
    val STATIC_BAR: ClosedFloatingPointRange<Float> = 0.3f..0.7f

    /** Start angle of the spinner's arc in degrees, clockwise from three o'clock. */
    fun spinnerStart(phase: Float): Float = phase.mod(1f) * 360f - 90f

    /** The spinner's arc, long enough to read as a ring in progress at every frame, never closed. */
    const val SPINNER_SWEEP: Float = 270f
}

/**
 * The phase of an activity animation, read in the draw phase only, so a running animation redraws without recomposing.
 * Null when the animation is static: animations are off on the device (the motion scale is 0, which collapses every
 * Compose animation to its end), so the caller draws a static frame that still says "busy".
 *
 * The loop runs on infinite-animation frames, which the platform may pause (and Compose tests cancel), and only while
 * [running], so a hidden indicator costs nothing.
 */
@Composable
internal fun rememberActivityPhase(running: Boolean, periodMillis: Long): ActivityPhaseState {
    val timing = LocalActivityTiming.current
    val state = remember { ActivityPhaseState(timing.stillFrame ?: ActivityFrames.STILL_FRAME) }
    LaunchedEffect(running, timing.stillFrame, periodMillis) {
        val still = timing.stillFrame
        if (still != null) {
            state.static = false
            state.phase = still
            return@LaunchedEffect
        }
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        state.static = scale == 0f
        if (!running || state.static) return@LaunchedEffect
        // Start where the first frame already was, so the moving segment does not jump on its first tick.
        val offset = state.phase
        val start = withInfiniteAnimationFrameNanos { it }
        while (true) {
            withInfiniteAnimationFrameNanos { nanos ->
                val elapsed = (nanos - start) / 1_000_000
                state.phase = (offset + elapsed.toFloat() / periodMillis).mod(1f)
            }
        }
    }
    return state
}

/** See [rememberActivityPhase]. [phase] is snapshot state; read it while drawing. */
internal class ActivityPhaseState(initial: Float) {
    var phase: Float by mutableFloatStateOf(initial)
    var static: Boolean by mutableStateOf(false)
}
