package io.github.johnnycube.poctos.domain.status

import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Whether no etcd member has had a leader for longer than an election takes, from polls of the member list. An
 * ordinary leader election leaves every member without a leader for a second or two, so one poll that finds no leader
 * anywhere proves nothing, and neither do two polls close together: a refresh by hand or a reopened list asks again
 * at once. Only a poll at least [Lasts] after the first that found no leader anywhere, which still finds none, makes it
 * [lasting]. Each poll must be complete and fresh: answers kept from the poll before never count.
 *
 * [since]: the monotonic time of the first complete poll that found no leader anywhere; null while some member has one
 * or no complete poll found none.
 */
data class NoLeaderWatch(val since: ComparableTimeMark? = null, val lasting: Boolean = false) {
    /**
     * A poll in which every control plane node answered afresh: [noLeaderAnywhere] as
     * [ClusterHealth.noMemberHasALeader] says of those answers, at [now].
     */
    fun polled(noLeaderAnywhere: Boolean, now: ComparableTimeMark): NoLeaderWatch = when {
        !noLeaderAnywhere -> NoLeaderWatch()
        since == null -> NoLeaderWatch(since = now)
        else -> copy(lasting = lasting || now - since >= Lasts)
    }

    /** A fresh answer that has a leader: whatever came before, the leader is back. */
    fun leaderSeen(): NoLeaderWatch = NoLeaderWatch()

    companion object {
        /**
         * Several times what an election takes (about a second with etcd's defaults, a heartbeat of 100 ms and an
         * election timeout of 1 s, which Talos keeps unless `cluster.etcd.extraArgs` changes them); "Every 30 s" sees
         * it at its second poll.
         */
        val Lasts: Duration = 10.seconds
    }
}
