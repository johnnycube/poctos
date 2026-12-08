package io.github.johnnycube.poctos.domain.usecase.write

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.model.allows
import io.github.johnnycube.poctos.domain.port.ActionLog
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.write.WriteDecisions
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

/** What taking a control plane node away does to etcd, from that node's member list. */
sealed interface EtcdRisk {
    /** [voting] members (learners do not vote); while this one is away, [remaining] remain, fewer than a quorum if [quorumLost]. */
    data class Remaining(val voting: Int, val remaining: Int, val quorumLost: Boolean) : EtcdRisk

    /** The only voting member, so the only control plane node: the Kubernetes API is down until it is back. */
    data object OnlyControlPlane : EtcdRisk

    /** The member list could not be read; the sheet says so instead of guessing. */
    data class Unreadable(val failure: TalosFailure) : EtcdRisk

    val severe: Boolean get() = this == OnlyControlPlane || (this is Remaining && quorumLost)

    companion object {
        fun of(members: List<EtcdMember>): EtcdRisk {
            val voting = members.count { !it.isLearner }
            if (voting <= 1) return OnlyControlPlane
            val remaining = voting - 1
            return Remaining(voting, remaining, quorumLost = remaining < voting / 2 + 1)
        }
    }
}

/** What the confirmation sheet of a write shows, or why there is none. */
sealed interface WritePlan {
    data class Failed(val failure: TalosFailure) : WritePlan

    /** The certificate's [roles] do not allow the action. */
    data class NotAllowed(val roles: List<String>) : WritePlan

    data object RequiresWindow : WritePlan

    /**
     * The node could not be asked who it is, so nothing confirms that the write would reach the machine the user sees.
     */
    data class Unverified(val failure: TalosFailure) : WritePlan

    /**
     * The node at [node] says it is [actual], not [expected], the machine the screen shows: discovery is published by the
     * machines themselves, and an address can belong to another machine by now. A blank [actual] is a node without a
     * name, which a typed confirmation could not name either.
     */
    data class OtherMachine(val node: String, val expected: String, val actual: String) : WritePlan

    /** Only with [WriteDecisions.REFUSE_ETCD_RISK]: the action would take etcd below quorum. */
    data class Refused(val risk: EtcdRisk) : WritePlan

    data class Ready(
        val clusterName: String,
        val roles: List<String>,
        val target: WriteTarget,
        val action: MachineActionKind,
        val friction: WriteFriction,
        /** Control plane nodes only. */
        val etcd: EtcdRisk?,
        /** Upgrades only: the release the node runs now. */
        val currentVersion: Outcome<TalosVersion>?,
        /** The last write to this machine, when its outcome is unknown: the sheet names it, the confirmation carries it. */
        val previousUnknown: LastWrite?,
    ) : WritePlan {
        /**
         * The hostname has characters outside printable ASCII. Talos takes them; some look like others (a Cyrillic "а"),
         * so the sheet asks to compare the name letter by letter.
         */
        val unusualHostname: Boolean get() = target.hostname.any { it.code !in 0x21..0x7E }
    }
}

/**
 * Prepares the confirmation of a write (spec, "Before the write"): the role, the window, that the node is the machine
 * shown, the friction, the etcd warning of a control plane node, the current version before an upgrade and an earlier
 * unknown outcome. `SendMachineWrite` checks the role, the friction, the window and the unknown outcome again; the
 * caller sends to [WritePlan.Ready.target], the machine as its node described itself.
 */
@Inject
class PlanMachineWrite(
    private val clusters: ClusterRepository,
    private val sessions: ClusterSessions,
    private val window: WriteWindow,
    private val log: ActionLog,
) {
    /**
     * [shown] is the machine as the screen shows it, from discovery. The node at its address is asked who it is: a
     * hostname other than the one shown is [WritePlan.OtherMachine], and the type it reports decides the etcd warning,
     * whatever discovery says. A type the node does not name counts as a control plane node, so the sheet warns rather
     * than not. [WritePlan.Ready.target] is the machine as the node described itself: the write is sent with it.
     */
    suspend operator fun invoke(cluster: ClusterId, shown: WriteTarget, action: MachineActionKind): WritePlan {
        val config = clusters.find(cluster) ?: return WritePlan.Failed(TalosFailure.UnknownCluster(cluster))
        val roles = config.identity.roles
        if (!roles.allows(action)) return WritePlan.NotAllowed(roles.names)
        if (!window.isOpen(cluster)) return WritePlan.RequiresWindow
        val session = when (val opened = sessions.open(cluster)) {
            is Outcome.Failure -> return WritePlan.Failed(opened.failure)
            is Outcome.Success -> opened.value
        }
        val identity = when (val answer = session.identity(shown.node)) {
            is Outcome.Failure -> return WritePlan.Unverified(answer.failure)
            is Outcome.Success -> answer.value
        }
        if (identity.hostname.isBlank() || identity.hostname != shown.hostname) {
            return WritePlan.OtherMachine(shown.node, shown.hostname, identity.hostname)
        }
        val target = WriteTarget(shown.node, identity.hostname, controlPlane = identity.machineType != MachineType.WORKER)
        val previous = LastWrite.of(log.observeLatestSent(cluster, target.node).first())?.takeIf { it.unknown }
        val (etcd, version) = coroutineScope {
            val members = if (target.controlPlane) async { session.etcdMembers(target.node) } else null
            val current = if (action == MachineActionKind.UPGRADE) async { session.version(target.node) } else null
            val risk = members?.await()?.let { answer ->
                when (answer) {
                    is Outcome.Success -> EtcdRisk.of(answer.value)
                    is Outcome.Failure -> EtcdRisk.Unreadable(answer.failure)
                }
            }
            Pair(risk, current?.await())
        }
        currentCoroutineContext().ensureActive()
        if (refuseEtcdRisk && etcd?.severe == true) return WritePlan.Refused(etcd)
        return WritePlan.Ready(
            clusterName = config.name,
            roles = roles.names,
            target = target,
            action = action,
            friction = WriteDecisions.friction(action, target),
            etcd = etcd,
            currentVersion = version,
            previousUnknown = previous,
        )
    }

    private val refuseEtcdRisk: Boolean get() = WriteDecisions.REFUSE_ETCD_RISK
}
