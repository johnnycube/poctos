package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.model.allows
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.usecase.write.EtcdRisk
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.WriteDecisions
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.TimeSource

/**
 * Reboot and shutdown of every node of a throwaway Talos cluster through the real gate and gateway, where
 * Talos refuses each before it acts: `POCTOS_IT_WRITE_TALOSCONFIG` names a talosconfig of that cluster, of any role.
 * Skipped unless it is set, and skipped whatever it names unless every node runs in docker on Talos 1.12 or newer
 * ([LiveCluster.Write.sessions] asks [LiveWriteGuard], talos-kmp's rule): a node in docker refuses reboot and shutdown with
 * `FAILED_PRECONDITION`, anything else would carry them out. No test here changes a machine; a real reboot cannot run
 * in docker. Prints the outcomes, never the talosconfig.
 *
 * Each write is planned (the node is asked who it is) and sent with the confirmation its friction asks for. A role that
 * allows it gets "not supported in container mode", unless etcd would not survive it (Q67): on a cluster of one
 * control plane node, as `talosctl cluster create docker` makes by default, that node's plan is refused as the only
 * control plane, and its send is not sent. A role that does not is refused by the gate before anything is
 * sent, and, sent once more as if the certificate were `os:admin`, refused by Talos with `PERMISSION_DENIED`: Talos
 * enforces the role whatever poctos believes it to be.
 *
 * ```
 * HOME=$D talosctl --talosconfig $D/talosconfig -e 10.57.0.2 -n 10.57.0.2 config new $D/reader --roles os:reader
 * POCTOS_IT_WRITE_TALOSCONFIG=$D/reader ./gradlew :data-talos:jvmTest --tests '*LiveTalosWritesTest*' --rerun
 * ```
 */
class LiveTalosWritesTest {
    @Test
    fun everyWriteToEveryNodeIsRefusedWhereItCannotChangeAnything() = runBlocking<Unit> {
        val live = LiveCluster.write()
        println("context ${live.name}: roles ${live.roles.names}")

        // The roles poctos records for the cluster: the certificate's, or os:admin to see Talos refuse by itself.
        for (recorded in listOf(live.roles, TalosRoles(setOf(TalosRole.ADMIN))).distinct()) {
            // Skipped here unless every member runs in docker on Talos 1.12 or newer (LiveWriteGuard).
            val guarded = live.sessions(recorded)
            val cluster = guarded.cluster
            val repository = guarded.repository
            val sessions = guarded.sessions
            val members = guarded.members
            try {
                val window = WriteWindow(TimeSource.Monotonic)
                val reauth = FakeReauth()
                val log = FakeActionLog()
                val seen = SeenLeaving()
                val plan = PlanMachineWrite(repository, sessions, window, log, seen, Clock.System)
                val send = SendMachineWrite(repository, sessions, window, log, seen, Clock.System, SequentialIds())
                val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(cluster.id)) as Outcome.Success).value
                assertIs<OpenWriteWindow.Result.Opened>(OpenWriteWindow(window, reauth)(cluster.id, proof))

                val controlPlanes = members.count { it.machineType.isControlPlane }
                for (member in members) {
                    val shown = WriteTarget(member.node, member.hostname, controlPlane = true)
                    for (action in listOf(MachineAction.Reboot, MachineAction.Shutdown)) {
                        val planned = plan(cluster.id, shown, action.kind)
                        val certificateAllows = live.roles.allows(action.kind)
                        val label = "${member.hostname} (${member.node}) ${action.kind}, recorded ${recorded.names}"
                        if (!recorded.allows(action.kind)) {
                            assertIs<WritePlan.NotAllowed>(planned, label)
                            val notSent = send(cluster.id, shown, action, Confirmation.Held())
                            assertEquals(WriteResult.NotSent(NotSentReason.NOT_ALLOWED), notSent, label)
                            println("$label: not allowed by the gate, nothing sent")
                            continue
                        }
                        if (planned is WritePlan.Refused) {
                            // Q67: etcd would not survive it; on a cluster of one control plane node that is the only one.
                            assertEquals(true, member.machineType.isControlPlane, label)
                            if (controlPlanes == 1) assertEquals(WritePlan.Refused(EtcdRisk.OnlyControlPlane), planned, label)
                            val notSent = send(cluster.id, shown, action, confirmationFor(WriteDecisions.friction(action.kind, shown)))
                            assertEquals(WriteResult.NotSent(NotSentReason.ETCD_QUORUM), notSent, label)
                            assertEquals(ActionOutcome.NOT_SENT, log.all.last().outcome, label)
                            println("$label: refused for etcd (${planned.risk}), nothing sent")
                            continue
                        }
                        val ready = assertIs<WritePlan.Ready>(planned, label)
                        val result = send(cluster.id, ready.target, action, confirmationFor(ready.friction))
                        println("$label: $result")
                        val failure = assertIs<WriteResult.Refused>(result, label).failure
                        if (certificateAllows) {
                            assertEquals("FAILED_PRECONDITION", assertIs<TalosFailure.Server>(failure, label).status, label)
                        } else {
                            assertIs<TalosFailure.PermissionDenied>(failure, label)
                        }
                        assertEquals(ActionOutcome.REFUSED, log.all.last().outcome, label)
                    }
                }
            } finally {
                sessions.disposeAll()
            }
        }
    }

    private fun confirmationFor(friction: WriteFriction): Confirmation = when (friction) {
        WriteFriction.Hold -> Confirmation.Held()
        is WriteFriction.TypedHostname -> Confirmation.Typed(friction.hostname)
    }
}
