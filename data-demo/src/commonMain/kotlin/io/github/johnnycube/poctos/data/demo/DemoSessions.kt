package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.LoadAverage
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.MemoryUsage
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkAddress
import io.github.johnnycube.poctos.domain.model.NetworkLink
import io.github.johnnycube.poctos.domain.model.NodeIdentity
import io.github.johnnycube.poctos.domain.model.NodeName
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.ReportedServer
import io.github.johnnycube.poctos.domain.model.ServiceStatus
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * Stands before the gateway: the demo cluster, known by its id alone (`ClusterId.isDemo`), gets a session of this module, and every
 * other one goes to [gateway] as it came. The demo has no identity, so nothing here asks for one, and the gateway hears nothing
 * of the demo. [window] is the app's one write authority: the demo takes the tickets of no other.
 */
class DemoSessionFactory(
    private val gateway: ClusterSessionFactory,
    private val window: WriteWindow,
    private val clock: Clock,
    timeSource: TimeSource.WithComparableMarks,
) : ClusterSessionFactory {
    private val machines = DemoMachines(clock, timeSource)

    override suspend fun create(
        cluster: TalosCluster,
        identity: suspend () -> Outcome<VaultSecret.TalosIdentity>,
    ): Outcome<ManagedClusterSession> =
        if (cluster.id.isDemo) Outcome.Success(DemoSession(machines, window, clock)) else gateway.create(cluster, identity)

    /** Whether the demo sends the tickets of [window] alone, by identity; for the app's graph test. */
    fun sendsOnlyTicketsOf(window: WriteWindow): Boolean = this.window === window

    /** Whether every other cluster goes to [gateway], by identity; for the app's graph test. */
    fun standsBefore(gateway: ClusterSessionFactory): Boolean = this.gateway === gateway
}

/** One visit to the demo's machines. What they do is [machines]', which outlives every session. */
internal class DemoSession(private val machines: DemoMachines, window: WriteWindow, private val clock: Clock) : ManagedClusterSession {
    private val closed = MutableStateFlow(false)

    override val clusterId: ClusterId = ClusterId.DEMO

    override val writes: MachineWrites = DemoWrites(machines, window, closed)

    override fun close() {
        closed.value = true
    }

    override suspend fun members(node: String?): Outcome<List<ClusterMember>> = answer(node) { DemoMachine.entries.map { it.member } }

    override suspend fun version(node: String?): Outcome<TalosVersion> = answer(node) { it.version }

    override suspend fun identity(node: String?): Outcome<NodeIdentity> = answer(node) { NodeIdentity(it.hostname, it.type) }

    override suspend fun machineStatus(node: String?): Outcome<MachineStatus> = answer(node, machines::status)

    override suspend fun services(node: String?): Outcome<List<ServiceStatus>> = answer(node, machines::services)

    override suspend fun memory(node: String?): Outcome<MemoryUsage> = answer(node) { it.memory }

    override suspend fun loadAverage(node: String?): Outcome<LoadAverage> = answer(node) { it.load }

    override suspend fun etcdMembers(node: String?): Outcome<List<EtcdMember>> = etcd(node) { DemoMachine.etcdMembers }

    override suspend fun etcdStatus(node: String?): Outcome<EtcdMemberStatus> = etcd(node) { it }

    /** etcd runs on the control plane machines only, and there it is the last to come up. */
    private suspend fun <T> etcd(node: String?, read: (EtcdMemberStatus) -> T): Outcome<T> = ask(node) { machine ->
        val status = machines.etcd(machine)
        when {
            status != null -> Outcome.Success(read(status))
            machine.controlPlane -> Outcome.Failure(TalosFailure.Unreachable("demo: etcd is not up yet"))
            else -> Outcome.Failure(TalosFailure.NotFound("demo: ${machine.hostname} runs no etcd"))
        }
    }

    override suspend fun disks(node: String?): Outcome<List<Disk>> = answer(node) { it.disks }

    override suspend fun networkLinks(node: String?): Outcome<List<NetworkLink>> = answer(node) { it.links }

    override suspend fun networkAddresses(node: String?): Outcome<List<NetworkAddress>> = answer(node) { it.addresses }

    override suspend fun mounts(node: String?): Outcome<List<Mount>> = answer(node) { it.mounts }

    /** None: there is no Kubernetes behind the demo that pock8s could open. */
    override suspend fun kubernetesEndpoint(node: String?): Outcome<ReportedServer?> = answer(node) { null }

    override suspend fun apiServerPort(node: String?, member: String): Outcome<Long?> = answer(node) { null }

    private suspend fun <T> answer(node: String?, read: (DemoMachine) -> T): Outcome<T> = ask(node) { Outcome.Success(read(it)) }

    /** What the machine that [node] names answers after a moment, or why it does not: as the gateway's session fails. */
    private suspend fun <T> ask(node: String?, read: (DemoMachine) -> Outcome<T>): Outcome<T> {
        if (node != null && !NodeName.isAskable(node)) return Outcome.Failure(TalosFailure.UnaskableNode)
        delay(LATENCY)
        val machine = machines.asked(node) ?: return Outcome.Failure(TalosFailure.NotFound("demo: there is no machine $node"))
        return silence(machine)?.let { Outcome.Failure(it) } ?: read(machine)
    }

    /** Why [machine] gives no answer now; null when it does. */
    private fun silence(machine: DemoMachine): TalosFailure? = when {
        closed.value -> TalosFailure.Unreachable(CLOSED)
        machines.phase(machine) == DemoPhase.AWAY -> TalosFailure.Unreachable(AWAY)
        else -> null
    }

    override fun log(node: String?, source: LogSource, tailLines: Int): Flow<LogEvent> = flow {
        val machine = when (val asked = ask(node) { Outcome.Success(it) }) {
            is Outcome.Failure -> return@flow emit(LogEvent.Failed(asked.failure))
            is Outcome.Success -> asked.value
        }
        val kept = DemoLogs.kept(machine, source, machines.startedAt(machine), clock.now())
            ?: return@flow emit(LogEvent.Failed(TalosFailure.Server("UNKNOWN", "demo: ${machine.hostname} has no such log")))
        val shown = when {
            tailLines == 0 -> emptyList()
            // The kernel log starts with what its buffer holds, whatever the tail.
            source == LogSource.Kernel -> kept
            else -> kept.takeLast(tailLines)
        }
        shown.forEach { emit(LogEvent.Line(LogLine(it))) }
        var index = kept.size
        while (true) {
            // A closed session ends its streams at once, not with the next line.
            withTimeoutOrNull(DemoLogs.EVERY) { closed.first { it } }
            silence(machine)?.let { return@flow emit(LogEvent.Failed(it)) }
            emit(LogEvent.Line(LogLine(DemoLogs.line(machine, source, index, clock.now()))))
            index++
        }
    }

    internal companion object {
        /** Long enough that the signs of progress are seen, short enough to be no wait. */
        val LATENCY: Duration = 300.milliseconds
        const val AWAY = "demo: this machine does not answer"
        const val CLOSED = "demo: the session was closed"
    }
}
