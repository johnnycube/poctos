package io.github.johnnycube.poctos.domain.usecase.write

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.model.allows
import io.github.johnnycube.poctos.domain.port.ActionLog
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.ShownWrite
import io.github.johnnycube.poctos.domain.write.TypedText
import io.github.johnnycube.poctos.domain.write.WriteDecisions
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlin.time.Clock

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

    /**
     * The write would take etcd below its quorum, or the only control plane node away, or poctos cannot tell
     * ([EtcdRisk.refused]): refused, with nothing to confirm.
     */
    data class Refused(val risk: EtcdRisk) : WritePlan

    data class Ready(
        val cluster: ClusterId,
        val clusterName: String,
        val roles: List<String>,
        val target: WriteTarget,
        val action: MachineActionKind,
        val friction: WriteFriction,
        /** Control plane nodes only: what remains of etcd, a quorum still. */
        val etcd: EtcdRisk.Remaining?,
        /**
         * A write to this machine whose outcome is unknown and that nothing resolved ([LastWrite.unresolved]): the sheet names
         * it, the confirmation carries it.
         */
        val previousUnknown: LastWrite?,
    ) : WritePlan {
        /**
         * The write this sheet is about: the confirmation carries it, and nothing else is confirmed by it. One object per plan,
         * which [TypedText] tells two sheets for the same write apart by.
         */
        val shown: ShownWrite = ShownWrite(cluster, target, action)

        /**
         * The hostname has characters outside printable ASCII. Talos takes them; some look like others (a Cyrillic "а"),
         * so the sheet asks to compare the name letter by letter.
         */
        val unusualHostname: Boolean get() = target.hostname.any { it.code !in 0x21..0x7E }
    }
}

/**
 * Prepares the confirmation of a write (spec, "Before the write"): the role, the window, that the node is the machine
 * shown, the friction, what etcd keeps without a control plane node, and an earlier unknown outcome. A write that etcd's
 * quorum or the only control plane node would not survive is [WritePlan.Refused]. `SendMachineWrite` checks the
 * role, the friction, the window, the unknown outcome and etcd again; the caller sends to [WritePlan.Ready.target], the
 * machine as its node described itself.
 */
@Inject
class PlanMachineWrite(
    private val clusters: ClusterRepository,
    private val sessions: ClusterSessions,
    private val window: WriteWindow,
    private val log: ActionLog,
    private val seen: SeenLeaving,
    private val clock: Clock,
) {
    /**
     * [shown] is the machine as the screen shows it, from discovery. The node at its address is asked who it is: a
     * hostname other than the one shown is [WritePlan.OtherMachine], and the type it reports decides whether etcd is
     * judged ([EtcdRisk.of]), whatever discovery says. A type the node does not name counts as a control plane node, so
     * etcd is judged rather than not. [WritePlan.Ready.target] is the machine as the node described itself: the write is
     * sent with it.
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
        val same = EtcdRisk.entriesOf(clusters, config)
        val previous = LastWrite.unresolved(log.observeSent(same.machine(target)).first())
        val etcd = if (target.controlPlane) EtcdRisk.of(session, target, log, seen, same, clock.now()) else null
        currentCoroutineContext().ensureActive()
        val remaining = when (etcd) {
            null -> null
            is EtcdRisk.Remaining -> if (etcd.refused) return WritePlan.Refused(etcd) else etcd
            EtcdRisk.OnlyControlPlane, is EtcdRisk.Unreadable -> return WritePlan.Refused(etcd)
        }
        return WritePlan.Ready(
            cluster = cluster,
            clusterName = config.name,
            roles = roles.names,
            target = target,
            action = action,
            friction = WriteDecisions.friction(action, target, config, clusters.observeAll().first()),
            etcd = remaining,
            previousUnknown = previous,
        )
    }
}
