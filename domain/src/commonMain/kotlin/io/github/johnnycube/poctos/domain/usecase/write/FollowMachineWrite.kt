package io.github.johnnycube.poctos.domain.usecase.write

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.model.flatMap
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Where a machine is after a write, as far as the polls saw it. */
enum class FollowStep {
    /** Running as before: the action has not shown yet. */
    WAITING,

    /** Rebooting, shutting down or upgrading. */
    LEAVING,
    OUT_OF_REACH,
    BOOTING,

    /** Running and ready again after it was seen leaving. The end. */
    BACK,

    /** Out of reach for [FollowMachineWrite.OFF_AFTER] after a shutdown. The end. */
    OFF,

    /**
     * After a shutdown, still failing to answer when the follow ran late, for a reason that is not plainly "out of
     * reach" (a TLS failure, a refusal): poctos cannot tell, and says it may be off. The end, so it never polls a
     * machine that is off forever.
     */
    MAYBE_OFF,
}

/** What the progress view shows. [startedAt] and [outOfReachSince] are monotonic marks. */
data class FollowState(
    val action: MachineActionKind,
    val startedAt: ComparableTimeMark,
    val step: FollowStep = FollowStep.WAITING,
    /** Whether a poll saw the machine leave "running"; without it, running and ready proves nothing. */
    val seenLeaving: Boolean = false,
    val status: MachineStatus? = null,
    /** The last poll's failure, when it failed. */
    val failure: TalosFailure? = null,
    val outOfReachSince: ComparableTimeMark? = null,
    /** Past [FollowMachineWrite.lateAfter] without the end: "not back yet", still polling. */
    val late: Boolean = false,
    /** After an upgrade, once back: the release that runs. */
    val version: Outcome<TalosVersion>? = null,
) {
    val done: Boolean get() = step == FollowStep.BACK || step == FollowStep.OFF || step == FollowStep.MAYBE_OFF

    /** Running and ready, never seen leaving, and late: "no restart seen", never "nothing happened". */
    val noRestartSeen: Boolean get() = late && !seenLeaving && step == FollowStep.WAITING
}

/**
 * Follows a machine after a write (spec, "After the write") by polling its `machineStatus` every [POLL], as talos-kmp
 * offers no progress stream. A read: the caller runs it through `WhileUnlocked`, and after a lock starts it again from
 * the last state it got. It ends when the machine is back, after an upgrade with its version, or, after a shutdown,
 * when it stayed out of reach for [OFF_AFTER].
 */
@Inject
class FollowMachineWrite(private val sessions: ClusterSessions, private val timeSource: TimeSource.WithComparableMarks) {
    /** The state right after the answer, to start from. */
    fun start(action: MachineActionKind): FollowState = FollowState(action, timeSource.markNow())

    operator fun invoke(cluster: ClusterId, node: String, from: FollowState): Flow<FollowState> = flow {
        var state = from
        while (!state.done) {
            val status = when (val opened = sessions.open(cluster)) {
                is Outcome.Failure -> opened
                is Outcome.Success -> opened.value.machineStatus(node)
            }
            state = next(state, status)
            if (state.step == FollowStep.BACK && state.action == MachineActionKind.UPGRADE) {
                state = state.copy(version = sessions.open(cluster).flatMap { it.version(node) })
            }
            emit(state)
            if (!state.done) delay(POLL)
        }
    }

    internal fun next(state: FollowState, answer: Outcome<MachineStatus>): FollowState {
        val late = state.startedAt.elapsedNow() >= lateAfter(state.action)
        return when (answer) {
            is Outcome.Success -> {
                val status = answer.value
                val step = when (status.stage) {
                    MachineStage.REBOOTING, MachineStage.SHUTTING_DOWN, MachineStage.UPGRADING, MachineStage.RESETTING -> FollowStep.LEAVING
                    MachineStage.BOOTING, MachineStage.INSTALLING -> FollowStep.BOOTING
                    MachineStage.RUNNING -> when {
                        status.ready && state.seenLeaving -> FollowStep.BACK
                        status.ready -> FollowStep.WAITING
                        state.seenLeaving -> FollowStep.BOOTING
                        else -> FollowStep.WAITING
                    }
                    MachineStage.MAINTENANCE, MachineStage.UNKNOWN -> state.step
                }
                state.copy(
                    step = step,
                    seenLeaving = state.seenLeaving || step != FollowStep.WAITING,
                    status = status,
                    failure = null,
                    outOfReachSince = null,
                    late = late,
                )
            }
            is Outcome.Failure -> {
                val failure = answer.failure
                // After a shutdown, a machine that left "running" and no longer answers is going away, whatever the
                // failure says: a machine half shut down can fail TLS or refuse before its port closes.
                val gone = failure.isConnectivity || (state.action == MachineActionKind.SHUTDOWN && state.seenLeaving)
                if (!gone) {
                    val maybeOff = state.action == MachineActionKind.SHUTDOWN && late
                    return state.copy(step = if (maybeOff) FollowStep.MAYBE_OFF else state.step, failure = failure, late = late)
                }
                val since = state.outOfReachSince ?: timeSource.markNow()
                val off = state.action == MachineActionKind.SHUTDOWN && since.elapsedNow() >= OFF_AFTER
                state.copy(
                    step = if (off) FollowStep.OFF else FollowStep.OUT_OF_REACH,
                    seenLeaving = true,
                    failure = failure,
                    outOfReachSince = since,
                    late = late,
                )
            }
        }
    }

    companion object {
        val POLL: Duration = 3.seconds

        /** A shut-down machine stays out of reach; a rebooting one comes back well within this. */
        val OFF_AFTER: Duration = 30.seconds

        fun lateAfter(action: MachineActionKind): Duration = if (action == MachineActionKind.UPGRADE) 20.minutes else 10.minutes
    }
}
