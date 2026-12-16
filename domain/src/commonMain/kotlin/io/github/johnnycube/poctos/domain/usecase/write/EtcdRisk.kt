package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SameCluster
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ActionLog
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.MachineApi
import io.github.johnnycube.poctos.domain.usecase.write.FollowMachineWrite.Companion.showsLeaving
import io.github.johnnycube.poctos.domain.write.SeenLeaving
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
         * back first ([backSince]). Talos answers the call at once and then works through its sequence: a reboot stops
         * the pods, then the services, etcd among them; a shutdown first cordons and drains the Kubernetes node. All that
         * time the machine answers, and its etcd votes, as before: only the write tells that it is on its way out. Past
         * [FollowMachineWrite.LATE_AFTER] a reboot is "not back yet"; a machine still away after this answers no etcd
         * status, or a stage other than running, which counts it out by itself.
         *
         * Only the writes of this phone's action log count, to the entries of the cluster with its CA: a write from
         * `talosctl` or another phone is not seen. And the window is measured on the phone's wall clock, so a clock that
         * jumps forward ends it early.
         */
        val AWAY_FOR: Duration = 15.minutes

        /**
         * Asks [api] what etcd keeps without [target], a control plane node, at [now]: discovery for the control plane
         * nodes; the etcd status of each of them at once, and of the others their machine status and the writes [log]
         * holds for each of them, by address or hostname, under any entry of [cluster] (its CA); and the
         * member list of the target, else of the first other node that answers it. A member counts as remaining only on
         * its own fresh answer ([judge]).
         */
        suspend fun of(
            api: MachineApi,
            target: WriteTarget,
            log: ActionLog,
            seen: SeenLeaving,
            cluster: SameCluster,
            now: Instant,
        ): EtcdRisk = coroutineScope {
            val discovered = when (val answer = api.members(target.node)) {
                is Outcome.Failure -> return@coroutineScope Unreadable(answer.failure)
                is Outcome.Success -> answer.value
            }
            val itself = discovered.firstOrNull { target.node in it.addresses }
            val others = discovered.filter { it.machineType.isControlPlane && it != itself && target.node !in it.addresses }
            val own = async { api.etcdStatus(target.node) }
            val asked = others.map { member -> async { other(api, member, log, seen, cluster, now) } }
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
            seen: SeenLeaving,
            cluster: SameCluster,
            now: Instant,
        ): Other = coroutineScope {
            val node = member.node
            val etcd = async { api.etcdStatus(node) }
            val machine = api.machineStatus(node)
            if (machine.showsLeaving()) cluster.registrations.forEach { seen.record(it, node, now) }
            val status = machine.getOrNull()
            val sent = sentWithin(member, log, cluster, now)
            val away = sent != null && !backSince(api, member, status, seen, cluster, sent)
            Other(node, etcd.await(), running = status?.stage == MachineStage.RUNNING, away = away)
        }

        /**
         * When the newest write that went out to [member] (accepted, or its outcome unknown, a started row alone
         * included) started, of every write to it (`SameMachine`) sent or answered less than [AWAY_FOR] before [now]. Every
         * attempt counts, not only the newest: an accepted reboot followed by a refused one is still under way. A refused
         * write or one not sent left the machine alone.
         */
        private suspend fun sentWithin(member: ClusterMember, log: ActionLog, cluster: SameCluster, now: Instant): Instant? =
            log.sentSince(cluster.machine(member.addresses.ifEmpty { listOf(member.node) }, member.hostname), now - AWAY_FOR)
                .groupBy { it.attempt }
                .values
                .filter { rows -> LastWrite.of(rows)?.outcome.let { it == ActionOutcome.ACCEPTED || it == ActionOutcome.UNKNOWN } }
                .map { rows -> rows.first().at }
                .maxOrNull()

        /**
         * Whether [member] came back after a write that started at [since]. All of these must hold:
         *
         * - It was seen leaving after [since] ([SeenLeaving]): a stage of leaving or booting, or out of reach, in a
         *   poll of the follower or of this judgement. Measured on Talos 1.14 (9 December 2026), a node on its way
         *   out answers its etcd service running and healthy, with the health change of its last boot, until it stops;
         *   so a fresh health change alone, a flap while it drains or a clock of its own that runs ahead, proves
         *   nothing. talos-kmp offers no boot time ([MachineApi] has none), so the departure is the boot evidence.
         * - Its etcd service runs, is healthy, and changed its health after [since], a time after the epoch: Talos
         *   reports Go's zero time (year 1) while a service has not started, which is no change at all.
         * - Its stage is running and it is ready ([status], the poll of this judgement).
         * - No follower still waits for it to stay ready ([SeenLeaving.isSettling]). Without a follower this judgement does
         *   not wait itself: what flaps after a reboot is Kubernetes' static pods, while etcd is asked for its own state
         *   here, for its vote in [judge], and for both again right before the send.
         */
        private suspend fun backSince(
            api: MachineApi,
            member: ClusterMember,
            status: MachineStatus?,
            seen: SeenLeaving,
            cluster: SameCluster,
            since: Instant,
        ): Boolean {
            if (status == null || status.stage != MachineStage.RUNNING || !status.ready) return false
            val nodes = member.addresses.ifEmpty { listOf(member.node) }
            if (!seen.after(cluster.registrations, nodes, since)) return false
            if (seen.isSettling(cluster.registrations, nodes)) return false
            val etcd = api.services(member.node).getOrNull()?.firstOrNull { it.id == "etcd" } ?: return false
            val changed = etcd.lastHealthChange?.takeIf { it > Instant.fromEpochSeconds(0) } ?: return false
            return etcd.state == "Running" && etcd.health == ServiceHealth.HEALTHY && changed > since
        }

        /** [cluster] with every entry imported with its CA, so a write through a second entry of it is seen. */
        suspend fun entriesOf(clusters: ClusterRepository, cluster: TalosCluster): SameCluster =
            SameCluster.of(cluster, clusters.observeAll().first())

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
