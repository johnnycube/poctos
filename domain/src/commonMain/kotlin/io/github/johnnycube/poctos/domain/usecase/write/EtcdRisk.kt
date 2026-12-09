package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ActionLog
import io.github.johnnycube.poctos.domain.port.MachineApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * What taking a control plane node away does to etcd (spec, "etcd's quorum and the only control plane"). Decided by
 * the owner on 8 December 2026 (Q67): a write that would leave etcd without a quorum, or that takes the only control
 * plane node away, is refused, and so is one whose consequence poctos cannot judge. Allowing them after a warning
 * waits for after 1.0.
 */
sealed interface EtcdRisk {
    /**
     * etcd's member list has [voting] voting members (learners do not vote). Of them, [remaining], the target not
     * counted, keep their vote while the target is away: each answered its own etcd status as a voting member that
     * follows a leader, its machine is running, and no write poctos sent is taking it away ([others]). A quorum needs
     * [needed] of [voting], as the cluster health counts it.
     */
    data class Remaining(val voting: Int, val remaining: Int) : EtcdRisk {
        val needed: Int get() = voting / 2 + 1
        val breaksQuorum: Boolean get() = remaining < needed
    }

    /** The only voting member, so the only control plane node: etcd and the Kubernetes API stop until it is back. */
    data object OnlyControlPlane : EtcdRisk

    /**
     * The machines or the etcd member list could not be read, or the target's own etcd member is not known for certain,
     * so what remains cannot be counted.
     */
    data class Unreadable(val failure: TalosFailure) : EtcdRisk

    /** Refused, with nothing to confirm (Q67). */
    val refused: Boolean
        get() = when (this) {
            is Remaining -> breaksQuorum
            OnlyControlPlane, is Unreadable -> true
        }

    /**
     * What one control plane node other than the target answered, for [judge]: its own etcd [status], whether its
     * machine status says [running], and whether a write poctos sent to it may still be taking it away ([away]).
     */
    data class Other(val node: String, val status: Outcome<EtcdMemberStatus>, val running: Boolean, val away: Boolean)

    companion object {
        /**
         * How long a sent reboot or shutdown keeps its machine from counting as remaining, unless the machine is seen
         * back first ([backSince]). Talos cordons and drains a node before it reboots or shuts it down, and all that time
         * the machine answers, and its etcd votes, as before: only the write tells that it is on its way out. Past
         * [FollowMachineWrite.LATE_AFTER] a reboot is "not back yet"; a machine still away after this answers no etcd
         * status, or a stage other than running, which counts it out by itself.
         */
        val AWAY_FOR: Duration = 15.minutes

        /**
         * Asks [api] what etcd keeps without [target], a control plane node of [cluster], at [now]: discovery for the
         * control plane nodes; the etcd status of each of them at once, and of the others their machine status and
         * the last write [log] holds for each of their addresses; and the member list of the target, else of the
         * first other node that answers it. A member counts as remaining only on its own fresh answer ([judge]).
         */
        suspend fun of(api: MachineApi, target: WriteTarget, log: ActionLog, cluster: ClusterId, now: Instant): EtcdRisk = coroutineScope {
            val discovered = when (val answer = api.members(target.node)) {
                is Outcome.Failure -> return@coroutineScope Unreadable(answer.failure)
                is Outcome.Success -> answer.value
            }
            val itself = discovered.firstOrNull { target.node in it.addresses }
            val others = discovered.filter { it.machineType.isControlPlane && it != itself && target.node !in it.addresses }
            val own = async { api.etcdStatus(target.node) }
            val asked = others.map { member -> async { other(api, member, log, cluster, now) } }
            val members = when (val list = memberList(api, listOf(target.node) + others.map(ClusterMember::node))) {
                is Outcome.Failure -> return@coroutineScope Unreadable(list.failure)
                is Outcome.Success -> list.value
            }
            judge(target, itself?.addresses.orEmpty(), members, own.await(), asked.awaitAll())
        }

        /**
         * The judgement of [of], on answers already in. The target's own member is the one its own etcd status names,
         * and the one [EtcdMember.of] finds for its addresses ([target]'s node and [addresses]) and hostname; when
         * neither names one, it is not known for certain, and nothing is counted. A member counts as remaining only
         * on the fresh answer of an [Other]: voting, with a leader, running, not [Other.away], and not the target. One
         * that does not answer, has no leader or is a learner does not, so a member already down is never counted
         * twice. A target that is a learner takes no vote away.
         */
        fun judge(
            target: WriteTarget,
            addresses: List<String>,
            members: List<EtcdMember>,
            own: Outcome<EtcdMemberStatus>,
            others: List<Other>,
        ): EtcdRisk {
            val voting = members.filter { !it.isLearner }
            val ownStatus = own.getOrNull()
            val listed = EtcdMember.of(members, listOf(target.node) + addresses, target.hostname)
            if (ownStatus == null && listed == null) {
                return Unreadable(own.failureOrNull() ?: TalosFailure.NotFound("etcd member of ${target.hostname}"))
            }
            val targetIsLearner = ownStatus?.isLearner ?: listed?.isLearner ?: false
            if (voting.size <= 1 && !targetIsLearner) return OnlyControlPlane
            val votingIds = voting.map { it.id }.toSet()
            val targetIds = setOfNotNull(ownStatus?.memberId, listed?.id)
            val remaining = others.asSequence()
                .filter { it.running && !it.away }
                .mapNotNull { it.status.getOrNull() }
                .filter { !it.isLearner && it.leaderId != 0UL && it.memberId in votingIds && it.memberId !in targetIds }
                .map { it.memberId }
                .toSet()
            return Remaining(voting.size, remaining.size)
        }

        private suspend fun other(
            api: MachineApi,
            member: ClusterMember,
            log: ActionLog,
            cluster: ClusterId,
            now: Instant,
        ): Other = coroutineScope {
            val node = member.node
            val status = async { api.etcdStatus(node) }
            val stage = async { api.machineStatus(node).getOrNull()?.stage }
            val sent = sentWithin(member, log, cluster, now)
            val away = sent != null && !backSince(api, node, sent)
            Other(node, status.await(), running = stage.await() == MachineStage.RUNNING, away = away)
        }

        /**
         * When the newest write poctos sent to [member], under any of its addresses, started, if it went out (accepted,
         * or its outcome unknown) less than [AWAY_FOR] before [now]. A refused write or one not sent left the machine
         * alone.
         */
        private suspend fun sentWithin(member: ClusterMember, log: ActionLog, cluster: ClusterId, now: Instant): Instant? =
            (member.addresses.ifEmpty { listOf(member.node) })
                .mapNotNull { address ->
                    val rows = log.observeLatestSent(cluster, address).first()
                    val write = LastWrite.of(rows) ?: return@mapNotNull null
                    rows.first().at.takeIf { write.outcome == ActionOutcome.ACCEPTED || write.outcome == ActionOutcome.UNKNOWN }
                }
                .filter { now - it < AWAY_FOR }
                .maxOrNull()

        /**
         * Whether the machine at [node] came back after a write that started at [since]: its etcd service runs, is
         * healthy, and changed its health after [since]. Its health changes when etcd stops and again when it starts
         * after the boot, so a machine still draining, whose etcd never stopped, shows an older change. The time is the
         * machine's clock against the phone's: a machine whose clock runs behind looks away for longer, which refuses
         * more, not less.
         */
        private suspend fun backSince(api: MachineApi, node: String, since: Instant): Boolean {
            val etcd = api.services(node).getOrNull()?.firstOrNull { it.id == "etcd" } ?: return false
            val changed = etcd.lastHealthChange ?: return false
            return etcd.state == "Running" && etcd.health == ServiceHealth.HEALTHY && changed > since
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
