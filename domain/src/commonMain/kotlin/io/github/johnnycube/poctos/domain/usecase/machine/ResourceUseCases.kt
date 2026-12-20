package io.github.johnnycube.poctos.domain.usecase.machine

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkDetail
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

// The parts of a machine that have a screen of their own (since 0.4), and the etcd answers the cluster health reads.
// Each asks one node, and each drops its answer for a caller that a lock cancelled, as the machine's own loads do.

private suspend fun <T> ClusterSessions.ask(cluster: ClusterId, call: suspend (ClusterSession) -> Outcome<T>): Outcome<T> =
    when (val opened = open(cluster)) {
        is Outcome.Failure -> opened
        is Outcome.Success -> call(opened.value)
    }.forActiveCaller()

/** The disks of [node], by their kernel name as Talos lists them. */
@Inject
class LoadDisks(private val sessions: ClusterSessions) {
    suspend operator fun invoke(cluster: ClusterId, node: String): Outcome<List<Disk>> = sessions.ask(cluster) { it.disks(node) }
}

/** The links and addresses of [node], both asked at once; a refused one fails only its own part. */
@Inject
class LoadNetwork(private val sessions: ClusterSessions) {
    suspend operator fun invoke(cluster: ClusterId, node: String): Outcome<NetworkDetail> = sessions.ask(cluster) { session ->
        coroutineScope {
            val links = async { session.networkLinks(node) }
            val addresses = async { session.networkAddresses(node) }
            Outcome.Success(NetworkDetail(links.await(), addresses.await()))
        }
    }
}

/** The mounts of [node], by where they are mounted, so a volume comes before the directories bound into it. */
@Inject
class LoadMounts(private val sessions: ClusterSessions) {
    suspend operator fun invoke(cluster: ClusterId, node: String): Outcome<List<Mount>> = sessions.ask(cluster) { session ->
        when (val mounts = session.mounts(node)) {
            is Outcome.Failure -> mounts
            is Outcome.Success -> Outcome.Success(mounts.value.sortedWith(compareBy<Mount> { it.target }.thenBy { it.id }))
        }
    }
}

/** The etcd status of one control plane [node], for the cluster's health. */
@Inject
class LoadEtcdStatus(private val sessions: ClusterSessions) {
    suspend operator fun invoke(cluster: ClusterId, node: String): Outcome<EtcdMemberStatus> = sessions.ask(cluster) { it.etcdStatus(node) }
}

/** The etcd members as one control plane [node] sees them, for the cluster's health. */
@Inject
class LoadEtcdMembers(private val sessions: ClusterSessions) {
    suspend operator fun invoke(
        cluster: ClusterId,
        node: String,
    ): Outcome<List<EtcdMember>> = sessions.ask(cluster) { it.etcdMembers(node) }
}
