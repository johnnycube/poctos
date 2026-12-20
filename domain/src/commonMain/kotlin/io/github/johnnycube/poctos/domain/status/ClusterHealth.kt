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

    /**
     * The hostname of the one machine it is about, whose own screen says more; null for what concerns the cluster, and for an etcd
     * member that is no machine of the list.
     */
    val machine: String? get() = null

    /** A machine that answered and is not running ready: unmet conditions, an upgrade, maintenance mode. */
    data class MachineNotReady(val hostname: String, val verdict: HealthVerdict) : HealthFinding {
        override val machine: String get() = hostname
        override val state: HealthState get() = verdict.state
    }

    /** A machine that cannot be reached: its health is not known. */
    data class MachineUnreachable(val hostname: String, val failure: TalosFailure) : HealthFinding {
        override val machine: String get() = hostname
        override val state: HealthState get() = HealthState.UNKNOWN
    }

    /** A machine that was reached and did not answer, as it refused or answered something else, or that has no name to ask it by. */
    data class MachineNotAsked(val hostname: String, val failure: TalosFailure) : HealthFinding {
        override val machine: String get() = hostname
        override val state: HealthState get() = stateOf(failure)
    }

    /** The etcd member of a control plane node has alarms or is still a learner. */
    data class EtcdNotHealthy(val hostname: String, val verdict: HealthVerdict) : HealthFinding {
        override val machine: String get() = hostname
        override val state: HealthState get() = verdict.state
    }

    /**
     * The etcd member of a control plane node has no leader at the moment ([EtcdMemberStatus.hasNoLeader]). Most
     * often an ordinary election runs, which ends within a second or two, so it is unknown, neither healthy nor lost.
     * [lasting]: no voting member that answered has had a leader for [NoLeaderWatch.Lasts] or longer, in complete polls
     * of fresh answers ([NoLeaderWatch]), which an election does not explain; a warning, and the quorum is lost
     * ([EtcdQuorumLost]).
     */
    data class EtcdNoLeader(val hostname: String, val lasting: Boolean = false) : HealthFinding {
        override val machine: String get() = hostname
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
        override val machine: String get() = hostname
        override val state: HealthState get() = stateOf(failure)
    }

    /** The etcd member list could not be asked of [hostname], so the quorum cannot be counted. */
    data class EtcdMembersNotAsked(val hostname: String, val failure: TalosFailure) : HealthFinding {
        override val machine: String get() = hostname
        override val state: HealthState get() = stateOf(failure)
    }

    /**
     * Every voting member that answered, [answered] of them, has had no leader for [NoLeaderWatch.Lasts] or longer, in
     * complete polls of fresh answers: etcd cannot write, and Kubernetes stops with it (see [ClusterHealth.of]).
     * When [notAnswered] control plane nodes did not answer, that is what the members the phone can reach show: the
     * others may have a leader among themselves, and the phone may be the one cut off, so the text says so.
     */
    data class EtcdQuorumLost(val answered: Int, val notAnswered: Int = 0) : HealthFinding {
        override val state: HealthState get() = HealthState.FAILED
    }

    /**
     * No voting member answered its etcd status: [notAnswered] of the [controlPlanes] control plane nodes did not, and
     * the others are learners. Whether etcd has its quorum cannot be judged from here; the phone may be the one cut off.
     */
    data class EtcdQuorumUnknown(val notAnswered: Int, val controlPlanes: Int) : HealthFinding {
        override val state: HealthState get() = HealthState.UNKNOWN
    }

    private companion object {
        /**
         * A part that could not be asked is not known: out of reach, without a name to ask by, or refused for the certificate's role, which
         * `os:reader` may be. Anything else the node answered instead is a failure.
         */
        fun stateOf(failure: TalosFailure): HealthState =
            if (failure.gaveNoAnswer || failure is TalosFailure.PermissionDenied) HealthState.UNKNOWN else HealthState.FAILED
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
 * Cluster health computed from what the member list already reads: the machine status of every member, and the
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
        val lasting = noLeaderLasting && noMemberHasALeader(controlPlanes, etcd)
        // Members whose state a finding of their own already says, or that are still asked: by the id they answered,
        // or as machines, paired with their member by EtcdMember.of.
        val coveredIds = mutableSetOf<ULong>()
        val coveredMachines = mutableListOf<ClusterMember>()
        for (member in controlPlanes) {
            val silent = machines[member.node].gaveNoAnswer()
            when (val answer = etcd[member.node]) {
                null -> coveredMachines += member
                is Outcome.Success -> {
                    val status = answer.value
                    coveredIds += status.memberId
                    val verdict = TalosHealth.of(status)
                    when {
                        verdict.state == HealthState.HEALTHY -> healthyMembers += status.memberId
                        status.hasNoLeader -> findings += HealthFinding.EtcdNoLeader(member.hostname, lasting)
                        else -> findings += HealthFinding.EtcdNotHealthy(member.hostname, verdict)
                    }
                }
                is Outcome.Failure -> {
                    coveredMachines += member
                    // Said once: a machine out of reach is not reached for etcd either.
                    if (!(silent && answer.failure.gaveNoAnswer)) {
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
                if (!(machines[from.node].gaveNoAnswer() && list.failure.gaveNoAnswer)) {
                    findings += HealthFinding.EtcdMembersNotAsked(from.hostname, list.failure)
                }
            }
            is Outcome.Success -> {
                val voting = list.value.filter { !it.isLearner }
                etcdVoting = voting.size
                etcdHealthy = voting.count { it.id in healthyMembers }
                val pairedIds = coveredMachines.mapNotNull { EtcdMember.of(list.value, it.addresses, it.hostname)?.id }.toSet()
                for (member in voting) {
                    if (member.id !in healthyMembers && member.id !in coveredIds && member.id !in pairedIds) {
                        findings += HealthFinding.EtcdMemberNotSeen(member.hostname)
                    }
                }
            }
        }
        quorum(controlPlanes, etcd, lasting)?.let { findings += it }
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
     * The quorum as far as the voting members that answered show it, judged once every control plane node has answered
     * or failed, so a slow one is not taken for a lost member:
     *
     * - A voting member that reports a leader shows the quorum: etcd runs Raft with CheckQuorum, so a leader that loses
     *   touch with a quorum steps down within an election timeout (1 s by default), and a follower that loses its
     *   leader campaigns after one and has no leader while it does (`becomePreCandidate`, `becomeCandidate`). A
     *   reported leader is therefore at most about an election timeout old. Members out of reach do not change that: the
     *   phone may be the one cut off.
     * - Learners have no say: they never campaign, so they can report a leader that is long gone.
     * - Every voting member that answered reports no leader ([noMemberHasALeader]): an election, unless it has lasted
     *   [NoLeaderWatch.Lasts] in complete polls of fresh answers ([lasting]); then the quorum is lost.
     * - No voting member answered: it cannot be judged.
     */
    private fun quorum(controlPlanes: List<ClusterMember>, etcd: Map<String, Outcome<EtcdMemberStatus>>, lasting: Boolean): HealthFinding? {
        if (controlPlanes.isEmpty() || !controlPlanes.all { it.node in etcd }) return null
        val voters = controlPlanes.mapNotNull { etcd[it.node]?.getOrNull() }.filter { !it.isLearner }
        return when {
            voters.isEmpty() -> HealthFinding.EtcdQuorumUnknown(
                controlPlanes.count {
                    etcd[it.node] is Outcome.Failure
                },
                controlPlanes.size,
            )
            voters.any { it.leaderId != 0UL } -> null
            lasting -> HealthFinding.EtcdQuorumLost(voters.size, controlPlanes.count { etcd[it.node] is Outcome.Failure })
            else -> null
        }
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

private fun Outcome<HealthVerdict>?.gaveNoAnswer(): Boolean = this?.failureOrNull()?.gaveNoAnswer == true
