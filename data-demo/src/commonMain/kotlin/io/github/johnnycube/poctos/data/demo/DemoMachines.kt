package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.model.ServiceStatus
import io.github.johnnycube.poctos.domain.model.UnmetCondition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.Clock
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeSource

/** Where a machine of the demo is between two writes. */
internal enum class DemoPhase { RUNNING, LEAVING, AWAY, BOOTING }

/**
 * What the machines of the demo do over time. There is one for the process, not one for a session: a lock in the middle of a
 * reboot closes the session and changes nothing here, and what holds a machine after a write (`MachineHolds`) lives as long. Nor
 * does it start over when the demo is removed and added again.
 *
 * A state follows from the last write to a machine and the time since, so nothing runs in the background. Durations come from
 * [timeSource], what is shown as a time from [clock]; no date is written down, so the demo looks the same in ten years.
 */
internal class DemoMachines(private val clock: Clock, private val timeSource: TimeSource.WithComparableMarks) {
    /** [upSince] is when the machine started before this write, which it says until it is away. */
    private class Write(val action: MachineActionKind, val at: ComparableTimeMark, val time: Instant, val upSince: Instant) {
        /** When the machine stops answering, comes up, and runs again, after [at]. */
        val leaves: Duration
        val boots: Duration

        init {
            when (action) {
                MachineActionKind.REBOOT -> {
                    leaves = REBOOTING
                    boots = REBOOTING + RESTARTING
                }
                MachineActionKind.SHUTDOWN -> {
                    leaves = SHUTTING_DOWN
                    boots = STAYS_OFF
                }
            }
        }

        val runs: Duration get() = boots + BOOTING

        fun phase(): DemoPhase {
            val since = at.elapsedNow()
            return when {
                since < leaves -> DemoPhase.LEAVING
                since < boots -> DemoPhase.AWAY
                since < runs -> DemoPhase.BOOTING
                else -> DemoPhase.RUNNING
            }
        }
    }

    /** [leader] leads etcd from [from] on; null for the leader there was when poctos started. */
    private class Election(val from: ComparableTimeMark?, val leader: DemoMachine, val term: Long)

    private class State(val acted: Map<DemoMachine, Write>, val elections: List<Election>)

    private val began: ComparableTimeMark = timeSource.markNow()
    private val start: Instant = clock.now()
    private val state = MutableStateFlow(State(emptyMap(), listOf(Election(from = null, DemoMachine.CP_1, FIRST_TERM))))

    fun phase(machine: DemoMachine): DemoPhase = state.value.phase(machine)

    private fun State.phase(machine: DemoMachine): DemoPhase = acted[machine]?.phase() ?: DemoPhase.RUNNING

    /** The machine a call reaches: the one [node] names, or without a name the first endpoint that answers. Null for no machine. */
    fun asked(node: String?): DemoMachine? = when (node) {
        null -> DemoMachine.endpoints.firstOrNull { phase(it) != DemoPhase.AWAY } ?: DemoMachine.endpoints.first()
        else -> DemoMachine.named(node)
    }

    /** Starts [action] on [machine] now; false when the machine is away and takes nothing. */
    fun act(machine: DemoMachine, action: MachineActionKind): Boolean {
        val write = Write(action, timeSource.markNow(), clock.now(), startedAt(machine))
        var taken = false
        state.update { now ->
            taken = now.phase(machine) != DemoPhase.AWAY
            if (!taken) return@update now
            State(now.acted + (machine to write), now.electionsAfter(machine, write))
        }
        return taken
    }

    /** etcd elects another leader when the one it has goes away, and keeps that one when the machine is back. */
    private fun State.electionsAfter(machine: DemoMachine, write: Write): List<Election> {
        val last = elections.last()
        if (last.leader != machine) return elections
        val next = DemoMachine.controlPlanes.firstOrNull { it != machine && phase(it) == DemoPhase.RUNNING } ?: return elections
        return listOf(last, Election(write.at + write.leaves, next, last.term + 1))
    }

    /** What a restart mends: only a machine that nobody restarted since poctos started is in trouble. */
    private fun inTrouble(machine: DemoMachine): Boolean = machine == DemoMachine.WORKER_3 && machine !in state.value.acted

    /** When the machine last started. */
    fun startedAt(machine: DemoMachine): Instant {
        val write = state.value.acted[machine] ?: return start - UP_FOR - machine.ordinal.minutes
        return when (write.phase()) {
            DemoPhase.LEAVING, DemoPhase.AWAY -> write.upSince
            DemoPhase.BOOTING, DemoPhase.RUNNING -> write.time + write.boots
        }
    }

    fun status(machine: DemoMachine): MachineStatus = when (phase(machine)) {
        DemoPhase.LEAVING -> notReady(
            when (state.value.acted[machine]?.action) {
                MachineActionKind.SHUTDOWN -> MachineStage.SHUTTING_DOWN
                else -> MachineStage.REBOOTING
            },
        )
        DemoPhase.BOOTING -> notReady(MachineStage.BOOTING)
        DemoPhase.RUNNING, DemoPhase.AWAY -> if (inTrouble(machine)) {
            MachineStatus(MachineStage.RUNNING, ready = false, listOf(UnmetCondition("nodeReady", "kubelet is not healthy")))
        } else {
            MachineStatus(MachineStage.RUNNING, ready = true, unmetConditions = emptyList())
        }
    }

    private fun notReady(stage: MachineStage) = MachineStatus(stage, ready = false, unmetConditions = emptyList())

    /**
     * The services of [machine]. One on its way out still answers as before, as a real one does. After a restart each service
     * changed its health once the machine ran again, which is later than the write: that is what tells the app that etcd is back.
     */
    fun services(machine: DemoMachine): List<ServiceStatus> {
        val booting = phase(machine) == DemoPhase.BOOTING
        val healthySince = startedAt(machine) + BOOTING
        return machine.services.map { id ->
            when {
                booting && id in STARTED_LAST -> ServiceStatus(id, "Waiting", ServiceHealth.UNKNOWN, "", lastHealthChange = null)
                id == DemoMachine.KUBELET && inTrouble(machine) ->
                    ServiceStatus(id, "Running", ServiceHealth.UNHEALTHY, "demo: the health check gets no answer", start - TROUBLE_FOR)
                id in WITHOUT_HEALTH_CHECK -> ServiceStatus(id, "Running", ServiceHealth.UNKNOWN, "", lastHealthChange = null)
                else -> ServiceStatus(id, "Running", ServiceHealth.HEALTHY, "", if (booting) startedAt(machine) else healthySince)
            }
        }
    }

    /** etcd as [machine] sees it, or null while it does not run there. Without two of the three there is no leader. */
    fun etcd(machine: DemoMachine): EtcdMemberStatus? {
        val now = state.value
        if (!machine.controlPlane || !now.votes(machine)) return null
        val leads = now.elections.last { it.from?.hasPassedNow() ?: true }
        val led = DemoMachine.controlPlanes.count { now.votes(it) } > DemoMachine.controlPlanes.size / 2 && now.votes(leads.leader)
        return EtcdMemberStatus(
            memberId = machine.etcdId,
            leaderId = if (led) leads.leader.etcdId else 0UL,
            dbSizeBytes = 41_943_040,
            dbSizeInUseBytes = 28_311_552,
            raftIndex = FIRST_INDEX + began.elapsedNow().inWholeSeconds * ENTRIES_A_SECOND,
            raftTerm = leads.term,
            isLearner = false,
            errors = if (led) emptyList() else listOf(EtcdMemberStatus.NO_LEADER_ERROR),
        )
    }

    private fun State.votes(machine: DemoMachine): Boolean = phase(machine).let { it == DemoPhase.RUNNING || it == DemoPhase.LEAVING }

    companion object {
        val REBOOTING: Duration = 5.seconds
        val RESTARTING: Duration = 15.seconds
        val BOOTING: Duration = 8.seconds
        val SHUTTING_DOWN: Duration = 6.seconds

        /** From a shutdown until the machine starts again by itself: nobody can press its button. */
        val STAYS_OFF: Duration = 3.minutes

        private val UP_FOR = 9.days
        private val TROUBLE_FOR = 40.minutes
        private const val FIRST_TERM = 7L
        private const val FIRST_INDEX = 1_204_811L
        private const val ENTRIES_A_SECOND = 3
        private val STARTED_LAST = setOf(DemoMachine.ETCD, DemoMachine.KUBELET)
        private val WITHOUT_HEALTH_CHECK = setOf("machined", "syslogd", "udevd")
    }
}
