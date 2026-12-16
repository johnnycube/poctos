package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.ComparableTimeMark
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
 *
 * It also keeps which machines a follower watches through their first seconds of "running and ready" ([settling]): the
 * follower does not call such a machine back yet, so the judgement does not either. Each follower has its own mark; one is
 * enough.
 */
class SeenLeaving {
    private val seen = MutableStateFlow<Map<Pair<ClusterId, String>, Instant>>(emptyMap())

    private data class Settling(val cluster: ClusterId, val node: String, val until: ComparableTimeMark)

    private val settling = MutableStateFlow<Map<Any, Settling>>(emptyMap())

    /** [follower] sees the machine answer again, but it may go once more: not back before [until]. Null ends that. */
    fun settling(follower: Any, cluster: ClusterId, node: String, until: ComparableTimeMark?) {
        settling.update { all ->
            val others = all.filter { (key, mark) -> key !== follower && !mark.until.hasPassedNow() }
            if (until == null) others else others + (follower to Settling(cluster, node, until))
        }
    }

    /** Whether a follower still waits for a machine at one of [nodes], under one of [clusters], to stay ready. */
    fun isSettling(clusters: Collection<ClusterId>, nodes: Collection<String>): Boolean =
        settling.value.values.any { it.cluster in clusters && it.node in nodes && !it.until.hasPassedNow() }

    fun record(cluster: ClusterId, node: String, at: Instant) {
        seen.update { all -> all + ((cluster to node) to maxOf(at, all[cluster to node] ?: at)) }
    }

    /** Whether a machine at one of [nodes], under one of [clusters], was seen leaving later than [since]. */
    fun after(clusters: Collection<ClusterId>, nodes: Collection<String>, since: Instant): Boolean {
        val all = seen.value
        return clusters.any { cluster -> nodes.any { node -> all[cluster to node]?.let { it > since } == true } }
    }
}
