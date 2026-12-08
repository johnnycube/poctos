package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.MachineApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * What taking a control plane node away does to etcd (spec, "etcd's quorum and the only control plane"). Decided by
 * the owner on 8 December 2026 (Q67): a write that would leave etcd without a quorum, or that takes the only control
 * plane node away, is refused, and so is one whose consequence poctos cannot judge. Allowing them after a warning
 * waits for after 1.0.
 */
sealed interface EtcdRisk {
    /**
     * etcd's member list has [voting] voting members (learners do not vote). Of them, [remaining], the target not
     * counted, answered their own etcd status as voting members that follow a leader: those keep their vote while the
     * target is away. A quorum needs [needed] of [voting], as the cluster health counts it.
     */
    data class Remaining(val voting: Int, val remaining: Int) : EtcdRisk {
        val needed: Int get() = voting / 2 + 1
        val breaksQuorum: Boolean get() = remaining < needed
    }

    /** The only voting member, so the only control plane node: etcd and the Kubernetes API stop until it is back. */
    data object OnlyControlPlane : EtcdRisk

    /** The machines or the etcd member list could not be read, so what remains cannot be counted. */
    data class Unreadable(val failure: TalosFailure) : EtcdRisk

    /** Refused, with nothing to confirm (Q67). */
    val refused: Boolean
        get() = when (this) {
            is Remaining -> breaksQuorum
            OnlyControlPlane, is Unreadable -> true
        }

    companion object {
        /**
         * Asks [api] what etcd keeps without [target], a control plane node: discovery for the control plane nodes, the
         * etcd status of each of them at once, and the member list of the target, else of the first other node that
         * answers it. A member counts as remaining only on its own fresh answer: voting, with a leader. One that does
         * not answer, has no leader or is a learner does not, so a member already down is never counted twice. A
         * target that is a learner takes no vote away.
         */
        suspend fun of(api: MachineApi, target: WriteTarget): EtcdRisk = coroutineScope {
            val discovered = when (val answer = api.members(target.node)) {
                is Outcome.Failure -> return@coroutineScope Unreadable(answer.failure)
                is Outcome.Success -> answer.value
            }
            val nodes = listOf(target.node) + discovered.filter { it.machineType.isControlPlane }.map(ClusterMember::node).filter { it != target.node }
            val statuses = nodes.map { node -> async { node to api.etcdStatus(node) } }.awaitAll().toMap()
            val members = when (val list = memberList(api, nodes)) {
                is Outcome.Failure -> return@coroutineScope Unreadable(list.failure)
                is Outcome.Success -> list.value
            }
            judge(target, members, statuses)
        }

        /** The judgement of [of], on answers already in. [statuses] holds the etcd status of each control plane node by node. */
        fun judge(target: WriteTarget, members: List<EtcdMember>, statuses: Map<String, Outcome<EtcdMemberStatus>>): EtcdRisk {
            val voting = members.filter { !it.isLearner }
            val own = statuses[target.node]?.getOrNull()
            val listed = members.firstOrNull { it.hostname == target.hostname }
            val targetIsLearner = own?.isLearner ?: listed?.isLearner ?: false
            if (voting.size <= 1 && !targetIsLearner) return OnlyControlPlane
            val votingIds = voting.map { it.id }.toSet()
            val withVote = statuses.values.mapNotNull { it.getOrNull() }
                .filter { !it.isLearner && it.leaderId != 0UL && it.memberId in votingIds }
                .map { it.memberId }
                .toSet()
            val remaining = withVote - setOfNotNull(own?.memberId, listed?.id)
            return Remaining(voting.size, remaining.size)
        }

        private suspend fun memberList(api: MachineApi, nodes: List<String>): Outcome<List<EtcdMember>> {
            var failed: Outcome.Failure? = null
            for (node in nodes) {
                when (val answer = api.etcdMembers(node)) {
                    is Outcome.Success -> return answer
                    is Outcome.Failure -> if (failed == null) failed = answer
                }
            }
            return failed ?: Outcome.Failure(TalosFailure.NotFound("no control plane node"))
        }
    }
}
