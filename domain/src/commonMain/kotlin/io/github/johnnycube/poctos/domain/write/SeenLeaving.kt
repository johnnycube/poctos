package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.Instant

/**
 * When poctos last saw a machine leave "running" (spec, "etcd's quorum and the only control plane"): a stage such as
 * rebooting, shutting down or booting, or out of reach. The follower of a write and the etcd judgement record what
 * their polls see; the judgement takes a machine a write was sent to as back only after one of them saw it leave.
 * Measured on 9 December 2026, a Talos node on its way out answers "running" for its etcd service, healthy, until it
 * stops: only its stage tells.
 *
 * Kept in memory for the life of the process, which is enough: a departure not seen in this run keeps the machine
 * away until `EtcdRisk.AWAY_FOR` has passed, the cautious side. The times are the phone's wall clock, as the action
 * log's are. Any thread may call it.
 */
class SeenLeaving {
    private val seen = MutableStateFlow<Map<Pair<ClusterId, String>, Instant>>(emptyMap())

    fun record(cluster: ClusterId, node: String, at: Instant) {
        seen.update { all -> all + ((cluster to node) to maxOf(at, all[cluster to node] ?: at)) }
    }

    /** Whether a machine at one of [nodes], under one of [clusters], was seen leaving later than [since]. */
    fun after(clusters: Collection<ClusterId>, nodes: Collection<String>, since: Instant): Boolean {
        val all = seen.value
        return clusters.any { cluster -> nodes.any { node -> all[cluster to node]?.let { it > since } == true } }
    }
}
