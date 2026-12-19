package io.github.johnnycube.poctos.domain.usecase.write

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.write.HeldMachine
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
     * Also for longer, while the node does not say that it is the machine whose hold would end: until the hold ended
     * ([UNCONFIRMED]).
     */
    SETTLING,

    /** Running and ready without a break for [FollowMachineWrite.READY_FOR] after it was seen leaving. The end. */
    BACK,

    /**
     * No answer in any look for [FollowMachineWrite.OFF_AFTER] after a shutdown: probably off. A phone without its network
     * sees the same, so it frees nothing and is looked at again until [FollowState.late]: then it is the end.
     */
    OFF,

    /**
     * After a shutdown, failing for [FollowMachineWrite.OFF_AFTER] when the follow ran late, for a reason that is not
     * plainly "out of reach" (a TLS failure, a refusal): poctos cannot tell, and says it may be off. The end, so it never
     * polls a machine that is off forever.
     */
    MAYBE_OFF,

    /**
     * Running and ready for [FollowMachineWrite.READY_FOR] as for [BACK], but the node gave another name than the write was
     * confirmed for, or none, and the hold has ended: it may be another machine. The end.
     */
    UNCONFIRMED,
}

/**
 * Looks in a row that failed alike, [gone] being out of reach: for how long poctos [lasted] looking at it, and when the last
 * one ended. Time in which nobody looked is not in it.
 */
data class FailedLooks(val gone: Boolean, val lasted: Duration, val at: ComparableTimeMark)

/** What the progress view shows. [startedAt] is a monotonic mark: 10 minutes after it are late, whoever looked meanwhile. */
data class FollowState(
    val action: MachineActionKind,
    val startedAt: ComparableTimeMark,
    val step: FollowStep = FollowStep.WAITING,
    /**
     * Whether a poll got a stage other than "running" ([FollowMachineWrite.LEAVING_STAGES]); without it, running and ready
     * proves nothing. A failed poll is none: the phone may have lost its network, and the write with it.
     */
    val seenLeaving: Boolean = false,
    val status: MachineStatus? = null,
    /** The last poll's failure, when it failed. */
    val failure: TalosFailure? = null,
    /** The looks that failed since the last one that did not. */
    val failed: FailedLooks? = null,
    /** Past [FollowMachineWrite.LATE_AFTER] without the end: "not back yet", still polling. */
    val late: Boolean = false,
    /** The write whose hold on the machine ends with this follow; null when none does, as after an unknown outcome. */
    val attempt: String? = null,
    /** The machine that write was confirmed for, the only one whose return ends the hold; null when nothing is held. */
    val held: HeldMachine? = null,
    /** Since when, and last when, the polls saw it running and ready without a break. */
    val readySince: ComparableTimeMark? = null,
    val readyAt: ComparableTimeMark? = null,
) {
    /** Nothing more is looked at. A machine that is probably off is, until late: someone may switch it on. */
    val done: Boolean
        get() = step == FollowStep.BACK || step == FollowStep.UNCONFIRMED ||
            (late && (step == FollowStep.OFF || step == FollowStep.MAYBE_OFF))

    /** Running and ready, never seen leaving, and late: "no restart seen", never "nothing happened". */
    val noRestartSeen: Boolean get() = late && !seenLeaving && step == FollowStep.WAITING
}

/**
 * Follows a machine after a write (spec, "After the write") by polling its `machineStatus` every [POLL], as talos-kmp
 * offers no progress stream. A read: the caller runs it through `WhileUnlocked`, and after a lock starts it again from
 * the last state it got. It ends when the machine is back, which takes [READY_FOR] of running and ready without a break
 * (measured on Talos 1.14.8: 6 of 15 reboots were ready, then not, then ready again about 15 seconds later), or, after a
 * shutdown, when the machine does not answer and [LATE_AFTER] has passed. Only "back" ends the write's hold on the machine
 * ([MachineHolds]): that a machine is off cannot be told from a phone that lost its network.
 *
 * A hold is found by address or name, so a follower may look at another machine: one that has the address now, or one of
 * the same name. Before "back" ends a hold, the node is asked who it is, and only the name the write was confirmed for
 * ends it; a node that says another name, or cannot say, does not, and is asked again until the hold ended by itself: then
 * the follow ends too, [FollowStep.UNCONFIRMED]. Two machines with one name are not
 * told apart by that, so a follower at another address than the write's starts without the departure seen there, and hands
 * on none of its own: it has to see the machine leave itself. A machine that came up at a new address is followed so too.
 *
 * A poll that shows the machine leaving or out of reach ([showsLeaving]) is recorded in [SeenLeaving], for the etcd judgement
 * of the next write, which asks for a second sign. The follow itself has none, so it takes only a stage for a departure.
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
        holds.acceptedOn(cluster, node)?.let { startOf(it, seenLeaving = it.seenLeaving) } ?: start(action)

    /**
     * The state to take over the follow of an accepted write from, one that another screen or an earlier run of the app sent,
     * for the screen of [shown]. The departure another follower saw counts only where [shown] is the machine of the write by
     * both its address and its name.
     */
    fun start(hold: WriteHold, shown: WriteTarget): FollowState =
        startOf(hold, seenLeaving = hold.seenLeaving && hold.machine == HeldMachine(shown.node, shown.hostname))

    private fun startOf(hold: WriteHold, seenLeaving: Boolean) =
        FollowState(hold.action, hold.since, seenLeaving = seenLeaving, attempt = hold.attempt, held = hold.machine)

    operator fun invoke(cluster: ClusterId, node: String, from: FollowState): Flow<FollowState> = flow {
        // What happened while nobody looked (a lock, a closed screen) is no time without a break, nor one out of reach.
        var state = from.copy(readySince = null, readyAt = null, failed = null)
        // This follower's own mark: another one of the same machine, that saw less of it, must not take it away.
        val follower = Any()
        while (!state.done) {
            val asked = timeSource.markNow()
            val status = when (val opened = sessions.open(cluster)) {
                is Outcome.Failure -> opened
                is Outcome.Success -> opened.value.machineStatus(node)
            }
            if (status.showsLeaving()) seen.record(cluster, node, clock.now())
            state = next(state, status, asked)
            if (state.step == FollowStep.BACK) state = state.copy(step = confirmed(state, cluster, node))
            seen.settling(follower, cluster, node, state.readySince?.takeIf { !state.done }?.let { it + READY_FOR })
            state.attempt?.let { attempt ->
                if (state.seenLeaving && node == state.held?.node) holds.sawLeaving(attempt)
                if (state.step == FollowStep.BACK) holds.ended(attempt)
            }
            emit(state)
            if (!state.done) delay(POLL)
        }
    }

    /**
     * What "back" is once the node was asked who it is: [FollowStep.BACK] if it is the machine whose hold that would end, or
     * nothing is held. If it gives another name or none, it is asked again while the hold may stand, and [FollowState.late] is
     * the end. A question that did not reach it says neither, so it is always asked again.
     */
    private suspend fun confirmed(state: FollowState, cluster: ClusterId, node: String): FollowStep {
        val held = state.held ?: return FollowStep.BACK
        val answer = when (val opened = sessions.open(cluster)) {
            is Outcome.Failure -> return FollowStep.SETTLING
            is Outcome.Success -> opened.value.identity(node)
        }
        return when {
            answer is Outcome.Success && answer.value.hostname == held.hostname -> FollowStep.BACK
            !state.late || (answer is Outcome.Failure && answer.failure.isConnectivity) -> FollowStep.SETTLING
            else -> FollowStep.UNCONFIRMED
        }
    }

    /** [state] after the look that was begun at [asked] and got [answer] just now. */
    internal fun next(
        state: FollowState,
        answer: Outcome<MachineStatus>,
        asked: ComparableTimeMark = timeSource.markNow(),
    ): FollowState {
        val late = state.startedAt.elapsedNow() >= LATE_AFTER
        return when (answer) {
            is Outcome.Success -> {
                val status = answer.value
                val seenLeaving = state.seenLeaving || status.stage in LEAVING_STAGES
                val now = timeSource.markNow()
                val ready = status.stage == MachineStage.RUNNING && status.ready && seenLeaving
                // Two looks further apart than the time itself say nothing about what was between them.
                val since = state.readySince?.takeIf { state.readyAt != null && now - state.readyAt < READY_FOR } ?: now
                val step = when (status.stage) {
                    MachineStage.REBOOTING, MachineStage.SHUTTING_DOWN, MachineStage.UPGRADING, MachineStage.RESETTING -> FollowStep.LEAVING
                    MachineStage.BOOTING, MachineStage.INSTALLING -> FollowStep.BOOTING
                    MachineStage.RUNNING -> when {
                        ready -> if (now - since >= READY_FOR) FollowStep.BACK else FollowStep.SETTLING
                        status.ready -> FollowStep.WAITING
                        seenLeaving -> FollowStep.BOOTING
                        else -> FollowStep.WAITING
                    }
                    MachineStage.MAINTENANCE, MachineStage.UNKNOWN -> when (state.step) {
                        FollowStep.LEAVING, FollowStep.BOOTING -> state.step
                        // It answers, so it is neither off nor out of reach.
                        else -> if (seenLeaving) FollowStep.BOOTING else FollowStep.WAITING
                    }
                }
                state.copy(
                    step = step,
                    seenLeaving = seenLeaving,
                    status = status,
                    failure = null,
                    failed = null,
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
                val failed = state.failedAgain(gone, asked)
                val silent = state.action == MachineActionKind.SHUTDOWN && failed.lasted >= OFF_AFTER
                if (!gone) {
                    val maybeOff = silent && late
                    // It says nothing new of the machine, so the last step stays; but it ends the time without a break.
                    val lastStep = if (state.step == FollowStep.SETTLING) FollowStep.BOOTING else state.step
                    return state.copy(
                        step = if (maybeOff) FollowStep.MAYBE_OFF else lastStep,
                        failure = failure,
                        failed = failed,
                        late = late,
                        readySince = null,
                        readyAt = null,
                    )
                }
                state.copy(
                    step = if (silent) FollowStep.OFF else FollowStep.OUT_OF_REACH,
                    failure = failure,
                    failed = failed,
                    late = late,
                    readySince = null,
                    readyAt = null,
                )
            }
        }
    }

    /**
     * The failed looks with one more, begun at [asked]. A pause before it begins them anew: nobody looked. A look itself
     * counts for [LONGEST_LOOK] at most, since the process may have been frozen in the middle of it.
     */
    private fun FollowState.failedAgain(gone: Boolean, asked: ComparableTimeMark): FailedLooks {
        val now = timeSource.markNow()
        val before = failed?.takeIf { it.gone == gone && asked - it.at < LONGEST_PAUSE }
        return FailedLooks(gone, before?.let { it.lasted + (now - it.at).coerceAtMost(LONGEST_LOOK) } ?: Duration.ZERO, now)
    }

    companion object {
        /**
         * Whether a poll of a machine's status shows it away from "running": a stage of leaving or coming back, or out
         * of reach. What [SeenLeaving] records, and what the etcd judgement takes as the departure a return needs, beside
         * etcd's own health change. For the follow a failed poll is no departure ([FollowState.seenLeaving]).
         */
        fun Outcome<MachineStatus>.showsLeaving(): Boolean = when (this) {
            is Outcome.Failure -> failure.isConnectivity
            is Outcome.Success -> value.stage in LEAVING_STAGES
        }

        /** The stages that prove a departure: all but "running" and the unknown one, a stage poctos has no name for. */
        internal val LEAVING_STAGES = setOf(
            MachineStage.REBOOTING,
            MachineStage.SHUTTING_DOWN,
            MachineStage.UPGRADING,
            MachineStage.RESETTING,
            MachineStage.BOOTING,
            MachineStage.INSTALLING,
            MachineStage.MAINTENANCE,
        )

        val POLL: Duration = 3.seconds

        /** Well over the [POLL] between two looks: with a longer one, nobody looked. */
        private val LONGEST_PAUSE: Duration = 10.seconds

        /** A look that fails can wait for several endpoints, each with its timeout. */
        private val LONGEST_LOOK: Duration = 15.seconds

        /** A shut-down machine stays out of reach; a rebooting one comes back well within this. */
        val OFF_AFTER: Duration = 30.seconds

        /** How long a machine must stay running and ready, look after look, to be back. */
        val READY_FOR: Duration = 15.seconds

        /** A reboot is back within minutes; past this the view says "not back yet" and keeps polling, and nothing is held. */
        val LATE_AFTER: Duration = MachineHolds.AT_MOST
    }
}
