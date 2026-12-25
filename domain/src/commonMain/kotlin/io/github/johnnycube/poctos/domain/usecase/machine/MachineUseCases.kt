package io.github.johnnycube.poctos.domain.usecase.machine

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.EtcdDetail
import io.github.johnnycube.poctos.domain.model.MachineDetail
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.NodeName
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The answer of a load, for a caller that is still active. A cancelled caller (the app locked) never resumes from a
 * suspension with a value, but a gateway call that ends without suspending again, or on the caller's own thread, would
 * hand its answer back all the same: this check stops it at the use case, whatever the gateway does.
 */
internal suspend fun <T> Outcome<T>.forActiveCaller(): Outcome<T> = also { currentCoroutineContext().ensureActive() }

/**
 * The machines of a cluster, as discovery lists them on whichever node answers first: every node has the same list. Sorted
 * control plane first, then by hostname, so the list reads the same on every refresh.
 *
 * Asked are the nodes of the talosconfig in their order that can be named ([NodeName]), at most [NODES_ASKED] of them, then the endpoint itself, which
 * answers when every node named is gone. The next one is asked when the one before is out of reach, failed in a way that says
 * nothing of the others, or has said nothing for [WAITS]; it is still waited for, so a slow first node loses nothing, and one
 * that answers is the only one asked. A node that just booted may know nobody yet: an empty list is the answer only when
 * every node asked gives one; beside a failure the failure is. A refusal ends it ([endsTheSearch]). After [AT_MOST] nobody is waited for any longer.
 */
@Inject
class LoadMembers(private val sessions: ClusterSessions, private val clusters: ClusterRepository) {
    suspend operator fun invoke(cluster: ClusterId): Outcome<List<ClusterMember>> {
        val config = clusters.find(cluster) ?: return Outcome.Failure(TalosFailure.UnknownCluster(cluster))
        val session = when (val opened = sessions.open(cluster)) {
            is Outcome.Failure -> return opened
            is Outcome.Success -> opened.value
        }
        val nodes = config.nodes.distinct().filter(NodeName::isAskable).take(NODES_ASKED)
        return when (val members = session.membersFromAny(nodes + null)) {
            is Outcome.Failure -> members
            is Outcome.Success -> Outcome.Success(
                members.value.sortedWith(compareBy<ClusterMember> { !it.machineType.isControlPlane }.thenBy { it.hostname }),
            )
        }.forActiveCaller()
    }

    private suspend fun ClusterSession.membersFromAny(nodes: List<String?>): Outcome<List<ClusterMember>> {
        val asked = mutableListOf<String?>()
        val failures = mutableMapOf<String?, TalosFailure>()
        val empty = mutableSetOf<String?>()
        val ended = mutableSetOf<String?>()
        val answer = withTimeoutOrNull(AT_MOST) {
            coroutineScope {
                // What a node said, or null when it is time not to wait for it alone.
                val answers = Channel<Pair<String?, Outcome<List<ClusterMember>>?>>(Channel.UNLIMITED)
                fun askNext() {
                    val node = nodes.getOrElse(asked.size) { return }
                    asked += node
                    launch { answers.send(node to members(node)) }
                    launch {
                        delay(WAITS)
                        answers.send(node to null)
                    }
                }
                askNext()
                var found: Outcome<List<ClusterMember>>? = null
                while (found == null && ended.size < nodes.size) {
                    val (node, members) = answers.receive()
                    val failure = members?.failureOrNull()
                    if (members == null) {
                        if (node == asked.last() && node !in ended) askNext()
                        continue
                    }
                    ended += node
                    when {
                        failure == null -> if (members.getOrNull().isNullOrEmpty()) empty += node else found = members
                        failure.endsTheSearch -> found = members
                        else -> failures[node] = failure
                    }
                    if (found == null && node == asked.last()) askNext()
                }
                // The others are not waited for: their answer would be the same list.
                coroutineContext.cancelChildren()
                found
            }
        }
        if (answer != null) return answer
        if (empty.size == nodes.size) return Outcome.Success(emptyList())
        // What a node said of itself says more than that the others are out of reach.
        asked.firstNotNullOfOrNull { node -> failures[node]?.takeIf { !it.isConnectivity } }?.let { return Outcome.Failure(it) }
        val first = failures[asked.first { it !in empty }] ?: TalosFailure.Timeout
        // Of a cluster without nodes only the endpoint is asked, as ever: nothing to tell apart. And where one gave an empty
        // list it would not be true that none of them answered.
        if (nodes.size == 1 || empty.isNotEmpty()) return Outcome.Failure(first)
        return Outcome.Failure(TalosFailure.NoNodeAnswered(asked.filterNotNull(), first))
    }

    /**
     * Whether no other node is asked after this failure. A refused certificate or role is refused by all. An endpoint that did
     * not prove to be this cluster's is never followed by another try that might be content with less. What keeps the app itself
     * from asking, the vault or Android, would only repeat, with a prompt each time. Named one by one, so that a new failure has
     * to be decided on.
     */
    private val TalosFailure.endsTheSearch: Boolean
        get() = when (this) {
            TalosFailure.Unauthenticated, is TalosFailure.PermissionDenied -> true
            is TalosFailure.ServerNameMismatch, is TalosFailure.TlsVersionUnsupported -> true
            TalosFailure.VaultLocked, TalosFailure.AuthenticationCancelled, TalosFailure.VaultKeyInvalidated, TalosFailure.VaultDamaged,
            TalosFailure.ClientKeyUnreadable, TalosFailure.VaultFileUnavailable, TalosFailure.KeystoreUnavailable,
            TalosFailure.SoftwareKeysOnly,
            TalosFailure.NoScreenLock, TalosFailure.TooManyTries, TalosFailure.PromptClosed, TalosFailure.ResetIncomplete,
            is TalosFailure.LocalNetworkDenied, is TalosFailure.UnknownCluster, is TalosFailure.InvalidTalosconfig,
            is TalosFailure.InvalidEndpoint,
            -> true
            is TalosFailure.Unreachable, TalosFailure.Timeout, is TalosFailure.NoNodeAnswered, TalosFailure.UnaskableNode -> false
            is TalosFailure.Server, is TalosFailure.Protocol, is TalosFailure.Unexpected, is TalosFailure.NotFound,
            is TalosFailure.UnknownResourceType,
            -> false
        }

    companion object {
        /** A node that answers does so well within this; one that is off says nothing until its call times out. */
        val WAITS: Duration = 3.seconds

        /** Below the 30 seconds of "Every 30 s", and enough for [NODES_ASKED] silent nodes and the endpoint after them. */
        val AT_MOST: Duration = 20.seconds

        const val NODES_ASKED: Int = 5
    }
}

/** The machine status of one node, for the status column of the member list. One call per node, one result per node. */
@Inject
class LoadMachineStatus(private val sessions: ClusterSessions) {
    suspend operator fun invoke(cluster: ClusterId, node: String): Outcome<MachineStatus> = when (val opened = sessions.open(cluster)) {
        is Outcome.Failure -> opened
        is Outcome.Success -> opened.value.machineStatus(node)
    }.forActiveCaller()
}

/**
 * Everything the machine screen shows about [node], each call on its own and all at once. A failing call fails only its
 * own part. For a control plane node the etcd calls join; for a worker they are not made at all.
 */
@Inject
class LoadMachine(private val sessions: ClusterSessions) {
    suspend operator fun invoke(cluster: ClusterId, node: String, controlPlane: Boolean): Outcome<MachineDetail> {
        val session = when (val opened = sessions.open(cluster)) {
            is Outcome.Failure -> return opened
            is Outcome.Success -> opened.value
        }
        val detail = coroutineScope {
            val version = async { session.version(node) }
            val status = async { session.machineStatus(node) }
            val services = async { session.services(node) }
            val memory = async { session.memory(node) }
            val load = async { session.loadAverage(node) }
            val etcdMembers = if (controlPlane) async { session.etcdMembers(node) } else null
            val etcdStatus = if (controlPlane) async { session.etcdStatus(node) } else null
            Outcome.Success(
                MachineDetail(
                    version = version.await(),
                    status = status.await(),
                    services = services.await(),
                    memory = memory.await(),
                    load = load.await(),
                    etcd = if (etcdMembers != null && etcdStatus != null) EtcdDetail(etcdMembers.await(), etcdStatus.await()) else null,
                ),
            )
        }
        return detail.forActiveCaller()
    }
}

/** Moves when screens should load again by themselves: after an unlock or a granted permission. */
@Inject
class ObserveReloads(private val sessions: ClusterSessions) {
    operator fun invoke(): StateFlow<Long> = sessions.revision
}
