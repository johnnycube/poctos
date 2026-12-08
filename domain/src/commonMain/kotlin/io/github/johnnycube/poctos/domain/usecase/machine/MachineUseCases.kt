package io.github.johnnycube.poctos.domain.usecase.machine

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.EtcdDetail
import io.github.johnnycube.poctos.domain.model.MachineDetail
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow

/**
 * The answer of a load, for a caller that is still active. A cancelled caller (the app locked) never resumes from a
 * suspension with a value, but a gateway call that ends without suspending again, or on the caller's own thread, would
 * hand its answer back all the same: this check stops it at the use case, whatever the gateway does.
 */
internal suspend fun <T> Outcome<T>.forActiveCaller(): Outcome<T> = also { currentCoroutineContext().ensureActive() }

/**
 * The machines of a cluster, as its default node knows them from discovery. Sorted control plane first, then by
 * hostname, so the list reads the same on every refresh.
 */
@Inject
class LoadMembers(private val sessions: ClusterSessions, private val clusters: ClusterRepository) {
    suspend operator fun invoke(cluster: ClusterId): Outcome<List<ClusterMember>> {
        val config = clusters.find(cluster) ?: return Outcome.Failure(TalosFailure.UnknownCluster(cluster))
        val session = when (val opened = sessions.open(cluster)) {
            is Outcome.Failure -> return opened
            is Outcome.Success -> opened.value
        }
        return when (val members = session.members(config.defaultNode)) {
            is Outcome.Failure -> members
            is Outcome.Success -> Outcome.Success(
                members.value.sortedWith(compareBy<ClusterMember> { !it.machineType.isControlPlane }.thenBy { it.hostname }),
            )
        }.forActiveCaller()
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
