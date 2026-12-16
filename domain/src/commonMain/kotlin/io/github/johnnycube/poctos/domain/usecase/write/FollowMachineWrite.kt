package io.github.johnnycube.poctos.domain.usecase.write

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.WriteHold
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.time.Clock
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Where a machine is after a write, as far as the polls saw it. */
enum class FollowStep {
    /** Running as before: the action has not shown yet. */
    WAITING,

    /** Rebooting or shutting down; also upgrading or resetting, should something else have started that. */
    LEAVING,
    OUT_OF_REACH,
    BOOTING,

    /**
     * Running and ready again after it was seen leaving, for less than [FollowMachineWrite.READY_FOR]: it may go once more.
     */
    SETTLING,

    /** Running and ready without a break for [FollowMachineWrite.READY_FOR] after it was seen leaving. The end. */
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
    /** Past [FollowMachineWrite.LATE_AFTER] without the end: "not back yet", still polling. */
    val late: Boolean = false,
    /** The write whose hold on the machine ends with this follow; null when none does, as after an unknown outcome. */
    val attempt: String? = null,
    /** Since when, and last when, the polls saw it running and ready without a break. */
    val readySince: ComparableTimeMark? = null,
    val readyAt: ComparableTimeMark? = null,
) {
    val done: Boolean get() = step == FollowStep.BACK || step == FollowStep.OFF || step == FollowStep.MAYBE_OFF

    /** Running and ready, never seen leaving, and late: "no restart seen", never "nothing happened". */
    val noRestartSeen: Boolean get() = late && !seenLeaving && step == FollowStep.WAITING
}

/**
 * Follows a machine after a write (spec, "After the write") by polling its `machineStatus` every [POLL], as talos-kmp
 * offers no progress stream. A read: the caller runs it through `WhileUnlocked`, and after a lock starts it again from
 * the last state it got. It ends when the machine is back, which takes [READY_FOR] of running and ready without a break
 * (measured on Talos 1.14.8: 6 of 15 reboots were ready, then not, then ready again about 15 seconds later), or, after a
 * shutdown, when it stayed out of reach for [OFF_AFTER]. Its end ends the write's hold on the machine ([MachineHolds]).
 * A poll that shows the machine leaving ([showsLeaving]) is recorded in [SeenLeaving], for the etcd judgement of the next
 * write.
 */
@Inject
class FollowMachineWrite(
    private val sessions: ClusterSessions,
    private val timeSource: TimeSource.WithComparableMarks,
    private val seen: SeenLeaving,
    private val clock: Clock,
    private val holds: MachineHolds,
) {
    /** The state right after an answer that holds nothing (an unknown outcome), to start from. */
    fun start(action: MachineActionKind): FollowState = FollowState(action, timeSource.markNow())

    /** The state right after [node] accepted a write sent through [cluster]. */
    fun start(cluster: ClusterId, node: String, action: MachineActionKind): FollowState =
        holds.acceptedOn(cluster, node)?.let(::start) ?: start(action)

    /** The state to take over the follow of an accepted write from, one that another screen or an earlier run of the app sent. */
    fun start(hold: WriteHold): FollowState =
        FollowState(hold.action, hold.since, seenLeaving = hold.seenLeaving, attempt = hold.attempt)

    operator fun invoke(cluster: ClusterId, node: String, from: FollowState): Flow<FollowState> = flow {
        // What happened while nobody looked (a lock, a closed screen) is no time without a break.
        var state = from.copy(readySince = null, readyAt = null)
        while (!state.done) {
            val status = when (val opened = sessions.open(cluster)) {
                is Outcome.Failure -> opened
                is Outcome.Success -> opened.value.machineStatus(node)
            }
            if (status.showsLeaving()) seen.record(cluster, node, clock.now())
            state = next(state, status)
            seen.settling(cluster, node, state.readySince?.takeIf { !state.done }?.let { it + READY_FOR })
            state.attempt?.let { attempt ->
                if (state.seenLeaving) holds.sawLeaving(attempt)
                if (state.done) holds.ended(attempt)
            }
            emit(state)
            if (!state.done) delay(POLL)
        }
    }

    internal fun next(state: FollowState, answer: Outcome<MachineStatus>): FollowState {
        val late = state.startedAt.elapsedNow() >= LATE_AFTER
        // A step that says nothing new keeps the last one; but an answer other than "ready" ends the time without a break.
        val lastStep = if (state.step == FollowStep.SETTLING) FollowStep.BOOTING else state.step
        return when (answer) {
            is Outcome.Success -> {
                val status = answer.value
                val now = timeSource.markNow()
                val ready = status.stage == MachineStage.RUNNING && status.ready && state.seenLeaving
                // Two looks further apart than the time itself say nothing about what was between them.
                val since = state.readySince?.takeIf { state.readyAt != null && now - state.readyAt < READY_FOR } ?: now
                val step = when (status.stage) {
                    MachineStage.REBOOTING, MachineStage.SHUTTING_DOWN, MachineStage.UPGRADING, MachineStage.RESETTING -> FollowStep.LEAVING
                    MachineStage.BOOTING, MachineStage.INSTALLING -> FollowStep.BOOTING
                    MachineStage.RUNNING -> when {
                        ready -> if (now - since >= READY_FOR) FollowStep.BACK else FollowStep.SETTLING
                        status.ready -> FollowStep.WAITING
                        state.seenLeaving -> FollowStep.BOOTING
                        else -> FollowStep.WAITING
                    }
                    MachineStage.MAINTENANCE, MachineStage.UNKNOWN -> lastStep
                }
                state.copy(
                    step = step,
                    seenLeaving = state.seenLeaving || step != FollowStep.WAITING,
                    status = status,
                    failure = null,
                    outOfReachSince = null,
                    late = late,
                    readySince = since.takeIf { ready },
                    readyAt = now.takeIf { ready },
                )
            }
            is Outcome.Failure -> {
                val failure = answer.failure
                // After a shutdown, a machine that left "running" and no longer answers is going away, whatever the
                // failure says: a machine half shut down can fail TLS or refuse before its port closes.
                val gone = failure.isConnectivity || (state.action == MachineActionKind.SHUTDOWN && state.seenLeaving)
                if (!gone) {
                    val maybeOff = state.action == MachineActionKind.SHUTDOWN && late
                    return state.copy(
                        step = if (maybeOff) FollowStep.MAYBE_OFF else lastStep,
                        failure = failure,
                        late = late,
                        readySince = null,
                        readyAt = null,
                    )
                }
                val since = state.outOfReachSince ?: timeSource.markNow()
                val off = state.action == MachineActionKind.SHUTDOWN && since.elapsedNow() >= OFF_AFTER
                state.copy(
                    step = if (off) FollowStep.OFF else FollowStep.OUT_OF_REACH,
                    seenLeaving = true,
                    failure = failure,
                    outOfReachSince = since,
                    late = late,
                    readySince = null,
                    readyAt = null,
                )
            }
        }
    }

    companion object {
        /**
         * Whether a poll of a machine's status shows it away from "running": a stage of leaving or coming back, or out
         * of reach. What [SeenLeaving] records, and what the etcd judgement takes as the departure a return needs.
         */
        fun Outcome<MachineStatus>.showsLeaving(): Boolean = when (this) {
            is Outcome.Failure -> failure.isConnectivity
            is Outcome.Success -> value.stage in LEAVING_STAGES
        }

        private val LEAVING_STAGES = setOf(
            MachineStage.REBOOTING,
            MachineStage.SHUTTING_DOWN,
            MachineStage.UPGRADING,
            MachineStage.RESETTING,
            MachineStage.BOOTING,
            MachineStage.INSTALLING,
            MachineStage.MAINTENANCE,
        )

        val POLL: Duration = 3.seconds

        /** A shut-down machine stays out of reach; a rebooting one comes back well within this. */
        val OFF_AFTER: Duration = 30.seconds

        /** How long a machine must stay running and ready, look after look, to be back. */
        val READY_FOR: Duration = 15.seconds

        /** A reboot is back within minutes; past this the view says "not back yet" and keeps polling, and nothing is held. */
        val LATE_AFTER: Duration = MachineHolds.AT_MOST
    }
}
