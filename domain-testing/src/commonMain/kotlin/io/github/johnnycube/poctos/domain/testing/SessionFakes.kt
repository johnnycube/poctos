package io.github.johnnycube.poctos.domain.testing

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
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.session.UnlockedWork
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.time.Duration

/** The read calls of the Talos API, as names, so a test can make one call of one node fail. */
enum class TalosCall {
    MEMBERS,
    VERSION,
    IDENTITY,
    MACHINE_STATUS,
    SERVICES,
    MEMORY,
    LOAD,
    ETCD_MEMBERS,
    ETCD_STATUS,
    DISKS,
    LINKS,
    ADDRESSES,
    MOUNTS,
    LOG,
    KUBERNETES_ENDPOINT,
    API_SERVER_PORT,
}

/** What one machine answers. Every part may be replaced; [failures] overrides single calls. */
data class FakeMachine(
    val member: ClusterMember,
    val version: TalosVersion = Fixtures.version(),
    val status: MachineStatus = Fixtures.runningStatus(),
    val services: List<ServiceStatus> = Fixtures.services(),
    val memory: MemoryUsage = Fixtures.memory(),
    val load: LoadAverage = Fixtures.load(),
    val etcdMembers: List<EtcdMember> = emptyList(),
    val etcdStatus: EtcdMemberStatus? = null,
    val disks: List<Disk> = Fixtures.disks(),
    val links: List<NetworkLink> = Fixtures.links(member.node),
    val addresses: List<NetworkAddress> = Fixtures.addresses(member.node),
    val mounts: List<Mount> = Fixtures.mounts(),
    /** What each log holds when a follow starts; a log that is not here fails as Talos fails a log it does not have. */
    val logs: Map<LogSource, List<String>> = Fixtures.logs(services),
    val failures: Map<TalosCall, TalosFailure> = emptyMap(),
    /** What the node itself says it is; discovery's record ([member]) by default. */
    val identity: NodeIdentity = NodeIdentity(member.hostname, member.machineType),
    /** The cluster's Kubernetes endpoint as this machine names it; null when it has no list of them. */
    val kubernetesEndpoint: ReportedServer? = null,
    /** The port discovery publishes for this machine's API server. */
    val apiServerPort: Long? = 6443L.takeIf { member.machineType.isControlPlane },
    /** The machines its discovery lists, none on a node that just booted; null for every machine of the session. */
    val discovered: List<ClusterMember>? = null,
)

/**
 * One followed log of a [FakeClusterSession]: what was asked, and a channel the test sends further events into, as a
 * node writes new lines. [cancelled] says that the collector went away before the stream ended, as a cancelled call
 * does on the wire.
 */
class FakeLogStream(val node: String?, val source: LogSource, val tailLines: Int) {
    val events: Channel<LogEvent> = Channel(Channel.UNLIMITED)
    var cancelled: Boolean = false
        internal set
    var ended: Boolean = false
        internal set

    fun line(text: String) {
        events.trySend(LogEvent.Line(LogLine(text)))
    }
}

/**
 * A live session over scripted machines. The member list is what [memberSource] (null: the endpoint) answers: every
 * machine's member entry, or [FakeMachine.discovered]. A node that is not scripted answers every call with `NotFound`, as apid does for an unknown
 * node; one that cannot be named at all answers as the gateway does, and no call is recorded. [latency] delays every call, for loading states. Every call is recorded with its node.
 *
 * [hold] keeps every call open until [release], as a server that has not answered yet: a closed session then fails
 * the calls still waiting with `Unreachable`, as the gateway's client does. A cancelled call ends at once and is
 * recorded in [cancelled], unless [ignoresCancellation] makes it wait for its answer anyway, as a gateway that cannot
 * stop a call would.
 */
class FakeClusterSession(
    override val clusterId: ClusterId,
    val machines: MutableMap<String, FakeMachine> = mutableMapOf(),
    var latency: Duration = Duration.ZERO,
) : ManagedClusterSession {
    var closed: Boolean = false
        private set
    val calls: MutableList<Pair<TalosCall, String?>> = mutableListOf()

    override val writes: FakeMachineWrites = FakeMachineWrites(clusterId)

    /**
     * Answers of `machineStatus` per node, one per call, in order; the last one repeats. For the progress after a write.
     * A node without a script answers from its [FakeMachine].
     */
    val statusScript: MutableMap<String, ArrayDeque<Outcome<MachineStatus>>> = mutableMapOf()

    /** Failures of whole calls, whatever the node: for example an endpoint that does not answer at all. */
    val failures: MutableMap<TalosCall, TalosFailure> = mutableMapOf()

    /** Calls no node answers: each ends as a timeout after this long, as the gateway's call timeout ends it. */
    val silent: MutableMap<TalosCall, Duration> = mutableMapOf()

    private var held: CompletableDeferred<Unit>? = null
    private var heldCalls: Set<TalosCall> = emptySet()
    private var heldNodes: Set<String?>? = null
    var ignoresCancellation: Boolean = false

    /** Calls that waited for their answer when they were cancelled. */
    val cancelled: MutableList<Pair<TalosCall, String?>> = mutableListOf()

    /** Calls waiting for their answer now. */
    var inFlight: Int = 0
        private set

    /** Every log followed, in order. A stream waits for its test's events after the scripted lines. */
    val logStreams: MutableList<FakeLogStream> = mutableListOf()

    /** How many calls were still waiting for their answer when the session was closed; null while it is open. */
    var inFlightAtClose: Int? = null
        private set

    /** Calls of [calls] from now on wait for [release]; only those to [nodes] when given, so others answer meanwhile. */
    fun hold(vararg calls: TalosCall = TalosCall.entries.toTypedArray(), nodes: Set<String?>? = null) {
        if (held == null) held = CompletableDeferred()
        heldCalls = calls.toSet()
        heldNodes = nodes
    }

    /** Answers the calls that wait, and lets the next ones answer at once. */
    fun release() {
        held?.complete(Unit)
        held = null
    }

    override fun close() {
        if (!closed) inFlightAtClose = inFlight
        closed = true
        release()
        // A closed client fails its streams, as the gateway's does.
        logStreams.filter { !it.ended }.forEach { it.events.trySend(LogEvent.Failed(TalosFailure.Unreachable("the client was closed"))) }
    }

    private suspend fun <T> answer(call: TalosCall, node: String?, value: (FakeMachine) -> T?): Outcome<T> {
        if (node != null && !NodeName.isAskable(node)) return Outcome.Failure(TalosFailure.UnaskableNode)
        calls += call to node
        if (latency > Duration.ZERO) delay(latency)
        held?.takeIf { call in heldCalls && heldNodes.let { it == null || node in it } }?.let { wait ->
            inFlight++
            if (ignoresCancellation) {
                withContext(NonCancellable) { wait.await() }
                inFlight--
            } else {
                // Like an HTTP call: its cancellation handler runs within the cancel, before the caller unwinds.
                suspendCancellableCoroutine<Unit> { continuation ->
                    val answered = wait.invokeOnCompletion {
                        inFlight--
                        continuation.resume(Unit)
                    }
                    continuation.invokeOnCancellation {
                        answered.dispose()
                        inFlight--
                        cancelled += call to node
                    }
                }
            }
            if (closed) return Outcome.Failure(TalosFailure.Unreachable("the client was closed"))
        }
        silent[call]?.let { timeout ->
            delay(timeout)
            return Outcome.Failure(TalosFailure.Timeout)
        }
        failures[call]?.let { return Outcome.Failure(it) }
        val machine = (if (node == null) machines.values.firstOrNull() else machines[node])
            ?: return Outcome.Failure(TalosFailure.NotFound("node $node not found"))
        machine.failures[call]?.let { return Outcome.Failure(it) }
        return value(machine)?.let { Outcome.Success(it) } ?: Outcome.Failure(TalosFailure.NotFound("no answer"))
    }

    override suspend fun members(node: String?): Outcome<List<ClusterMember>> = answer(TalosCall.MEMBERS, node) { machine ->
        machine.discovered ?: machines.values.map { it.member }
    }

    override suspend fun version(node: String?): Outcome<TalosVersion> = answer(TalosCall.VERSION, node) { it.version }

    override suspend fun identity(node: String?): Outcome<NodeIdentity> = answer(TalosCall.IDENTITY, node) { it.identity }

    override suspend fun machineStatus(node: String?): Outcome<MachineStatus> {
        val scripted = node?.let { statusScript[it] }?.takeIf { it.isNotEmpty() }
        if (scripted != null) {
            calls += TalosCall.MACHINE_STATUS to node
            if (latency > Duration.ZERO) delay(latency)
            return if (scripted.size > 1) scripted.removeFirst() else scripted.first()
        }
        return answer(TalosCall.MACHINE_STATUS, node) { it.status }
    }

    override suspend fun services(node: String?): Outcome<List<ServiceStatus>> = answer(TalosCall.SERVICES, node) { it.services }

    override suspend fun memory(node: String?): Outcome<MemoryUsage> = answer(TalosCall.MEMORY, node) { it.memory }

    override suspend fun loadAverage(node: String?): Outcome<LoadAverage> = answer(TalosCall.LOAD, node) { it.load }

    override suspend fun etcdMembers(node: String?): Outcome<List<EtcdMember>> = answer(TalosCall.ETCD_MEMBERS, node) { m ->
        m.etcdMembers.takeIf { m.member.machineType.isControlPlane }
    }

    override suspend fun etcdStatus(node: String?): Outcome<EtcdMemberStatus> = answer(TalosCall.ETCD_STATUS, node) { it.etcdStatus }

    override suspend fun disks(node: String?): Outcome<List<Disk>> = answer(TalosCall.DISKS, node) { it.disks }

    override suspend fun networkLinks(node: String?): Outcome<List<NetworkLink>> = answer(TalosCall.LINKS, node) { it.links }

    override suspend fun networkAddresses(node: String?): Outcome<List<NetworkAddress>> = answer(TalosCall.ADDRESSES, node) { it.addresses }

    override suspend fun mounts(node: String?): Outcome<List<Mount>> = answer(TalosCall.MOUNTS, node) { it.mounts }

    override suspend fun kubernetesEndpoint(node: String?): Outcome<ReportedServer?> =
        answer(TalosCall.KUBERNETES_ENDPOINT, node) { Answer(it.kubernetesEndpoint) }.unwrap()

    override suspend fun apiServerPort(node: String?, member: String): Outcome<Long?> =
        answer(TalosCall.API_SERVER_PORT, node) { Answer(machines.values.firstOrNull { it.member.id == member }?.apiServerPort) }.unwrap()

    /** An answer that may be "none", which [answer] would take for a machine without one. */
    private class Answer<T>(val value: T)

    private fun <T> Outcome<Answer<T>>.unwrap(): Outcome<T> = when (this) {
        is Outcome.Failure -> this
        is Outcome.Success -> Outcome.Success(value.value)
    }

    /**
     * The scripted lines of the log (the last [tailLines] of a service log, the whole kernel log, none for 0), then
     * whatever the test sends into the stream's [FakeLogStream.events], until an end or the collector's cancellation.
     */
    override fun log(node: String?, source: LogSource, tailLines: Int): Flow<LogEvent> = flow {
        if (node != null && !NodeName.isAskable(node)) {
            emit(LogEvent.Failed(TalosFailure.UnaskableNode))
            return@flow
        }
        calls += TalosCall.LOG to node
        if (latency > Duration.ZERO) delay(latency)
        val machine = if (node == null) machines.values.firstOrNull() else machines[node]
        val failure = failures[TalosCall.LOG]
            ?: if (machine == null) {
                TalosFailure.NotFound("node $node not found")
            } else {
                machine.failures[TalosCall.LOG]
                    ?: if (source in machine.logs) null else unknownLog(source)
            }
        val stream = FakeLogStream(node, source, tailLines).also { logStreams += it }
        val refused = if (closed) TalosFailure.Unreachable("the client was closed") else failure
        if (refused != null) {
            stream.ended = true
            emit(LogEvent.Failed(refused))
            return@flow
        }
        val scripted = machine?.logs?.get(source).orEmpty()
        val start = when {
            tailLines == 0 -> emptyList()
            source is LogSource.Service -> scripted.takeLast(tailLines)
            else -> scripted
        }
        try {
            start.forEach { emit(LogEvent.Line(LogLine(it))) }
            for (event in stream.events) {
                emit(event)
                if (event !is LogEvent.Line) {
                    stream.ended = true
                    return@flow
                }
            }
        } finally {
            if (!stream.ended) stream.cancelled = true
        }
    }

    /** Talos answers a log it does not keep with the status UNKNOWN. */
    private fun unknownLog(source: LogSource): TalosFailure =
        TalosFailure.Server("UNKNOWN", "log \"${(source as? LogSource.Service)?.id ?: "kernel"}\" was not registered")
}

/** Creates sessions from [script], which fills each new session. [failure] makes every create fail. */
class FakeClusterSessionFactory(
    var failure: TalosFailure? = null,
    private val script: (TalosCluster, FakeClusterSession) -> Unit = { _, _ -> },
) : ClusterSessionFactory {
    val created: MutableList<FakeClusterSession> = mutableListOf()
    var identitiesRead: Int = 0
        private set

    override suspend fun create(
        cluster: TalosCluster,
        identity: suspend () -> Outcome<VaultSecret.TalosIdentity>,
    ): Outcome<ManagedClusterSession> {
        failure?.let { return Outcome.Failure(it) }
        when (val read = identity()) {
            is Outcome.Failure -> return read
            is Outcome.Success -> identitiesRead++
        }
        val session = FakeClusterSession(cluster.id).also { script(cluster, it) }
        created += session
        return Outcome.Success(session)
    }
}

/**
 * Sessions without a gate, for use cases and screens: [open] hands out [session] of the cluster (created on first use
 * and filled by [script]), or [failures] of the cluster. Records lock, resume and renew. [whileUnlocked] is the
 * registry's own ([UnlockedWork]): [disposeAll] cancels its work before it closes the sessions. Unlike the registry
 * it starts unlocked, as the app is when a screen exists.
 */
class FakeClusterSessions(private val script: (ClusterId, FakeClusterSession) -> Unit = { _, _ -> }) : ClusterSessions {
    private val sessions = mutableMapOf<ClusterId, FakeClusterSession>()
    private val mutableLive = MutableStateFlow<List<ClusterSession>>(emptyList())
    private val mutableRevision = MutableStateFlow(0L)

    val failures: MutableMap<ClusterId, TalosFailure> = mutableMapOf()
    var suspended: Boolean = false
        private set
    var disposeAllCount: Int = 0
        private set
    var resumeCount: Int = 0
        private set
    var renewCount: Int = 0
        private set
    val disposed: MutableList<ClusterId> = mutableListOf()
    private val work = UnlockedWork(unlocked = true)

    override val live: StateFlow<List<ClusterSession>> = mutableLive.asStateFlow()
    override val revision: StateFlow<Long> = mutableRevision.asStateFlow()

    fun session(id: ClusterId): FakeClusterSession = sessions.getOrPut(id) { FakeClusterSession(id).also { script(id, it) } }

    override suspend fun open(id: ClusterId): Outcome<ClusterSession> {
        if (suspended) return Outcome.Failure(TalosFailure.VaultLocked)
        failures[id]?.let { return Outcome.Failure(it) }
        val session = session(id)
        mutableLive.value = listOf(session) + mutableLive.value.filter { it.clusterId != id }
        return Outcome.Success(session)
    }

    override suspend fun dispose(id: ClusterId) {
        disposed += id
        sessions.remove(id)?.close()
        mutableLive.value = mutableLive.value.filter { it.clusterId != id }
    }

    override suspend fun renew() {
        renewCount++
        mutableRevision.value++
    }

    override suspend fun whileUnlocked(work: suspend CoroutineScope.() -> Unit) = this.work.run(work)

    override suspend fun disposeAll() {
        disposeAllCount++
        work.end()
        suspended = true
        sessions.values.forEach { it.close() }
        sessions.clear()
        mutableLive.value = emptyList()
    }

    override suspend fun resume() {
        resumeCount++
        suspended = false
        work.begin()
        mutableRevision.value++
    }
}
