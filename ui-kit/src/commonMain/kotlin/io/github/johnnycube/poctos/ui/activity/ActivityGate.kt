package io.github.johnnycube.poctos.ui.activity

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * When busy indicators appear and how they move. One rule for the bar, skeletons and button progress, so a fast answer
 * shows nothing at all and a slow one never blinks:
 *
 * - [showAfter]: an indicator appears only after this much continuous activity. Most answers on a good connection
 *   arrive before it, and an indicator that flashes for 80 ms reads as a glitch, not as work.
 * - [minimumShown]: once visible it stays this long, so the end of the wait is not a flicker either.
 * - [fade]: in and out, short enough not to delay the content.
 *
 * [stillFrame] pins the animation to one frame and is meant for screenshot tests and previews ([Still]): busy states
 * then render the same on every machine. Production code never sets it.
 */
@Immutable
data class ActivityTiming(
    val showAfter: Duration = 400.milliseconds,
    val minimumShown: Duration = 500.milliseconds,
    val fade: Duration = 150.milliseconds,
    /** A fixed phase in `[0, 1)` of every activity animation, or null to animate. */
    val stillFrame: Float? = null,
) {
    /** No delay and no minimum: an indicator follows its activity exactly. */
    val immediate: Boolean get() = showAfter <= Duration.ZERO && minimumShown <= Duration.ZERO

    companion object {
        val Default: ActivityTiming = ActivityTiming()

        /**
         * Shows at once, hides at once, draws one fixed frame: busy states in screenshot tests are deterministic. The
         * frame is one where the bar's moving segment and the spinner's arc are both clearly visible.
         */
        val Still: ActivityTiming = ActivityTiming(Duration.ZERO, Duration.ZERO, Duration.ZERO, stillFrame = ActivityFrames.STILL_FRAME)
    }
}

/** The timing every activity indicator below reads. The app keeps [ActivityTiming.Default]; `ui-testing` sets [ActivityTiming.Still]. */
val LocalActivityTiming = staticCompositionLocalOf { ActivityTiming.Default }

/** Where one indicator stands. Times are milliseconds of a monotonic clock (the frame clock in the app). */
sealed interface ActivityPhase {
    /** Nothing to show. */
    data object Idle : ActivityPhase

    /** Active since [since], not shown yet: it may still end before anyone needs to see it. */
    data class Pending(val since: Long) : ActivityPhase

    /** Active and visible since [since]. */
    data class Shown(val since: Long) : ActivityPhase

    /** No longer active, but visible since [since] and held until the minimum time is over. */
    data class Holding(val since: Long) : ActivityPhase

    val visible: Boolean get() = this is Shown || this is Holding
}

/**
 * The timing rule as a pure state machine, so it is unit tested with a fake clock. Call [next] whenever the activity
 * changes and again at [wakeAt]; the composable driver (`rememberActivityShown`) does both on the frame clock.
 */
class ActivityGate(private val timing: ActivityTiming) {
    private val delay = timing.showAfter.inWholeMilliseconds
    private val minimum = timing.minimumShown.inWholeMilliseconds

    fun next(phase: ActivityPhase, active: Boolean, now: Long): ActivityPhase = when (phase) {
        ActivityPhase.Idle -> when {
            !active -> ActivityPhase.Idle
            delay <= 0 -> ActivityPhase.Shown(now)
            else -> ActivityPhase.Pending(now)
        }
        is ActivityPhase.Pending -> when {
            !active -> ActivityPhase.Idle
            // Shown from now, not from the deadline: a late frame must not shorten the minimum time on screen.
            now - phase.since >= delay -> ActivityPhase.Shown(now)
            else -> phase
        }
        is ActivityPhase.Shown -> when {
            active -> phase
            now - phase.since >= minimum -> ActivityPhase.Idle
            else -> ActivityPhase.Holding(phase.since)
        }
        is ActivityPhase.Holding -> when {
            // Activity that comes back while the indicator is still up continues it instead of restarting the delay.
            active -> ActivityPhase.Shown(phase.since)
            now - phase.since >= minimum -> ActivityPhase.Idle
            else -> phase
        }
    }

    /** When [next] must run again without a change of the activity, or null when only a change can move [phase]. */
    fun wakeAt(phase: ActivityPhase): Long? = when (phase) {
        is ActivityPhase.Pending -> phase.since + delay
        is ActivityPhase.Holding -> phase.since + minimum
        ActivityPhase.Idle, is ActivityPhase.Shown -> null
    }
}
