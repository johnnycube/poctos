package io.github.johnnycube.poctos.domain.status

import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure

/**
 * One thing that keeps a cluster from being healthy, by glyph and word. Every text in it comes from the cluster
 * (hostnames, reasons, alarms) and is drawn as untrusted text.
 */
sealed interface HealthFinding {
    val state: HealthState

    /** A machine that answered and is not running ready: unmet conditions, an upgrade, maintenance mode. */
    data class MachineNotReady(val hostname: String, val verdict: HealthVerdict) : HealthFinding {
        override val state: HealthState get() = verdict.state
    }

    /** A machine that cannot be reached: its health is not known. */
    data class MachineUnreachable(val hostname: String, val failure: TalosFailure) : HealthFinding {
        override val state: HealthState get() = HealthState.UNKNOWN
    }

    /** A machine that was reached and did not answer: refused, or answered something else. */
    data class MachineNotAsked(val hostname: String, val failure: TalosFailure) : HealthFinding {
        override val state: HealthState get() = stateOf(failure)
    }

    /** The etcd member of a control plane node has alarms or is still a learner. */
    data class EtcdNotHealthy(val hostname: String, val verdict: HealthVerdict) : HealthFinding {
        override val state: HealthState get() = verdict.state
    }

    /**
     * The etcd member of a control plane node has no leader at the moment ([EtcdMemberStatus.hasNoLeader]). Most
     * often an ordinary election runs, which ends within a second or two, so it is unknown, neither healthy nor lost.
     * [lasting]: no control plane node that answered has had a leader for [NoLeaderWatch.Lasts] or longer, in complete
     * polls of fresh answers ([NoLeaderWatch]), which an election does not explain; a warning, and the quorum counts the
     * member as lost.
     */
    data class EtcdNoLeader(val hostname: String, val lasting: Boolean = false) : HealthFinding {
        override val state: HealthState get() = if (lasting) HealthState.WARNING else HealthState.UNKNOWN
    }

    /**
     * A voting member of etcd's member list that is not healthy and not one of the control plane nodes discovery
     * lists: a machine that died or was wiped without leaving etcd. Its vote still counts towards the quorum.
     */
    data class EtcdMemberNotSeen(val name: String) : HealthFinding {
        override val state: HealthState get() = HealthState.WARNING
    }

    /** Discovery lists machines but no control plane node, so etcd could not be judged at all. */
    data object NoControlPlane : HealthFinding {
        override val state: HealthState get() = HealthState.UNKNOWN
    }

    /** The etcd status of a control plane node could not be asked, for example with a certificate that may not. */
    data class EtcdNotAsked(val hostname: String, val failure: TalosFailure) : HealthFinding {
        override val state: HealthState get() = stateOf(failure)
    }

    /** The etcd member list could not be asked of [hostname], so the quorum cannot be counted. */
    data class EtcdMembersNotAsked(val hostname: String, val failure: TalosFailure) : HealthFinding {
        override val state: HealthState get() = stateOf(failure)
    }

    /**
     * Fewer voting members that follow a leader ([withLeader]) than a quorum needs: etcd cannot write, and Kubernetes
     * stops with it. Alarms do not take a member's vote away; they are findings of their own.
     */
    data class EtcdQuorumLost(val withLeader: Int, val voting: Int) : HealthFinding {
        val needed: Int get() = voting / 2 + 1
        override val state: HealthState get() = HealthState.FAILED
    }

    private companion object {
        /**
         * A part that could not be asked is not known: out of reach, or refused for the certificate's role, which
         * `os:reader` may be. Anything else the node answered instead is a failure.
         */
        fun stateOf(failure: TalosFailure): HealthState =
            if (failure.isConnectivity || failure is TalosFailure.PermissionDenied) HealthState.UNKNOWN else HealthState.FAILED
    }
}

/**
 * The health of a cluster as far as it is known: the findings, most urgent first, and how many machines are still
 * asked. It never waits for the slowest machine: what has answered is judged at once, and a machine still asked
 * counts as neither healthy nor a finding.
 */
data class ClusterHealthReport(
    val findings: List<HealthFinding>,
    /** Answers still out: a machine's status, the etcd status of a control plane node, the etcd member list. */
    val asking: Int,
    /** Machines that answered ready, of [machines]. */
    val ready: Int,
    val machines: Int,
    /** Healthy voting etcd members, of [etcdVoting]; null while the member list is not known. */
    val etcdHealthy: Int?,
    val etcdVoting: Int?,
) {
    /**
     * Healthy only when every machine and etcd member answered and nothing was found. Fewer healthy voting members than
     * voting ones is never healthy, whatever explains it.
     */
    val state: HealthState
        get() = when {
            findings.isNotEmpty() -> HealthState.worstOf(findings.map { it.state })
            asking > 0 -> HealthState.PROGRESSING
            etcdHealthy != null && etcdVoting != null && etcdHealthy < etcdVoting -> HealthState.WARNING
            else -> HealthState.HEALTHY
        }
}

/**
 * Cluster health computed from what the member list already reads (P3-4): the machine status of every member, and the
 * etcd status of every control plane node with the member list of one of them. Not Talos's own health check
 * (`talosctl health`), which runs on a node for minutes and needs Kubernetes credentials; poctos asks each machine on
 * its own, so one machine out of reach never holds back the others.
 */
object ClusterHealth {
    /**
     * [machines] holds each member's answer by its node: its verdict or its failure; a member not in it is still asked.
     * [etcd] holds the etcd status of each control plane node the same way. [etcdMembers] is the member list and the
     * node it came from, the first control plane node that answered it, or the last one asked when none did; null
     * while it is asked, or when the cluster lists no control plane node. [noLeaderLasting]: no member has had a leader
     * for long ([NoLeaderWatch.lasting]); it counts only while [etcd] still shows no leader anywhere
     * ([noMemberHasALeader]).
     */
    fun of(
        members: List<ClusterMember>,
        machines: Map<String, Outcome<HealthVerdict>>,
        etcd: Map<String, Outcome<EtcdMemberStatus>>,
        etcdMembers: Pair<ClusterMember, Outcome<List<EtcdMember>>>?,
        noLeaderLasting: Boolean = false,
    ): ClusterHealthReport {
        val findings = mutableListOf<HealthFinding>()
        val controlPlanes = members.filter { it.machineType.isControlPlane }
        var asking = 0
        var ready = 0
        for (member in members) {
            val etcdPending = member.machineType.isControlPlane && member.node !in etcd
            when (val answer = machines[member.node]) {
                null -> asking++
                is Outcome.Success -> {
                    if (answer.value.state == HealthState.HEALTHY) {
                        ready++
                    } else {
                        findings += HealthFinding.MachineNotReady(member.hostname, answer.value)
                    }
                    if (etcdPending) asking++
                }
                is Outcome.Failure -> {
                    findings += if (answer.failure.isConnectivity) {
                        HealthFinding.MachineUnreachable(member.hostname, answer.failure)
                    } else {
                        HealthFinding.MachineNotAsked(member.hostname, answer.failure)
                    }
                    if (etcdPending) asking++
                }
            }
        }
        if (members.isNotEmpty() && controlPlanes.isEmpty()) findings += HealthFinding.NoControlPlane
        val healthyMembers = mutableSetOf<ULong>()
        // Voting members that follow a leader have their vote, alarms or not: etcd's alarms are the cluster's, listed by
        // every member alike, and say nothing of the raft. Each alarm stays a finding of its own.
        val withVote = mutableSetOf<ULong>()
        // Members in an election, alarms or not: unknown, counted neither as having their vote nor as lost, until it
        // lasts too long for one.
        val withoutLeader = mutableSetOf<ULong>()
        val lasting = noLeaderLasting && noMemberHasALeader(controlPlanes, etcd)
        // Members whose state a finding of their own already says, or that are still asked, by id and by hostname.
        val coveredIds = mutableSetOf<ULong>()
        val coveredHosts = mutableSetOf<String>()
        for (member in controlPlanes) {
            val unreachable = machines[member.node].isUnreachable()
            when (val answer = etcd[member.node]) {
                null -> coveredHosts += member.hostname
                is Outcome.Success -> {
                    val status = answer.value
                    coveredIds += status.memberId
                    val verdict = TalosHealth.of(status)
                    if (!status.isLearner) {
                        if (status.leaderId == 0UL) withoutLeader += status.memberId else withVote += status.memberId
                    }
                    when {
                        verdict.state == HealthState.HEALTHY -> healthyMembers += status.memberId
                        status.hasNoLeader -> findings += HealthFinding.EtcdNoLeader(member.hostname, lasting)
                        else -> findings += HealthFinding.EtcdNotHealthy(member.hostname, verdict)
                    }
                }
                is Outcome.Failure -> {
                    coveredHosts += member.hostname
                    // Said once: a machine out of reach is not reached for etcd either.
                    if (!(unreachable && answer.failure.isConnectivity)) {
                        findings += HealthFinding.EtcdNotAsked(member.hostname, answer.failure)
                    }
                }
            }
        }
        var etcdHealthy: Int? = null
        var etcdVoting: Int? = null
        when (val list = etcdMembers?.second) {
            null -> if (etcdMembers == null && controlPlanes.isNotEmpty()) asking++
            is Outcome.Failure -> {
                val from = etcdMembers.first
                // Folded as the etcd status is: a node out of reach answers no member list either.
                if (!(machines[from.node].isUnreachable() && list.failure.isConnectivity)) {
                    findings += HealthFinding.EtcdMembersNotAsked(from.hostname, list.failure)
                }
            }
            is Outcome.Success -> {
                val voting = list.value.filter { !it.isLearner }
                etcdVoting = voting.size
                etcdHealthy = voting.count { it.id in healthyMembers }
                for (member in voting) {
                    if (member.id !in healthyMembers && member.id !in coveredIds && member.hostname !in coveredHosts) {
                        findings += HealthFinding.EtcdMemberNotSeen(member.hostname)
                    }
                }
                // Counted only once every control plane node answered, so a slow one is not taken for a lost member,
                // and a member in an election may still have its vote: lost only when even those would not do. Once
                // no leader has lasted too long for an election, those members are lost too.
                val allAnswered = controlPlanes.all { it.node in etcd }
                val votes = voting.count { it.id in withVote }
                val maybe = if (lasting) 0 else voting.count { it.id in withoutLeader }
                if (allAnswered && voting.isNotEmpty() && votes + maybe < voting.size / 2 + 1) {
                    findings += HealthFinding.EtcdQuorumLost(votes, voting.size)
                }
            }
        }
        return ClusterHealthReport(
            findings = findings.sortedByDescending { it.state.severity },
            asking = asking,
            ready = ready,
            machines = members.size,
            etcdHealthy = etcdHealthy,
            etcdVoting = etcdVoting,
        )
    }

    /**
     * Whether every control plane node answered its etcd status, and each voting member that answered it has leader 0,
     * at least one: what complete polls must show, [NoLeaderWatch.Lasts] apart, before a missing leader is no election.
     * Alarms do not matter here: they are the cluster's, not the member's, and a member with one is no more led. A
     * node that failed to answer, and a learner, have no say: a cluster whose reachable voting members never find a
     * leader has lost its quorum, whether or not one more member is out of reach.
     */
    fun noMemberHasALeader(controlPlanes: List<ClusterMember>, etcd: Map<String, Outcome<EtcdMemberStatus>>): Boolean {
        if (!controlPlanes.all { it.node in etcd }) return false
        val voters = controlPlanes.mapNotNull { (etcd[it.node] as? Outcome.Success)?.value }.filter { !it.isLearner }
        return voters.isNotEmpty() && voters.all { it.leaderId == 0UL }
    }
}

private fun Outcome<HealthVerdict>?.isUnreachable(): Boolean = this?.failureOrNull()?.isConnectivity == true
