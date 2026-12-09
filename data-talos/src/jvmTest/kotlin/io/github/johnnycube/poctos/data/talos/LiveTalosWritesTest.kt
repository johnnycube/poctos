package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.model.allows
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.session.DefaultClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import io.github.johnnycube.poctos.domain.usecase.write.EtcdRisk
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.WriteDecisions
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.TimeSource

/**
 * Reboot and shutdown of every node of a throwaway Talos cluster through the real gate and gateway, where
 * Talos refuses each before it acts: `POCTOS_IT_WRITE_TALOSCONFIG` names a talosconfig of that cluster, of any role.
 * Skipped unless it is set, and skipped whatever it names unless every node runs in docker on Talos 1.12 or newer
 * ([LiveWriteGuard], talos-kmp's rule): a node in docker refuses reboot and shutdown with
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
        val path = System.getenv("POCTOS_IT_WRITE_TALOSCONFIG").orEmpty()
        assumeTrue("POCTOS_IT_WRITE_TALOSCONFIG is not set", path.isNotEmpty())
        val preview = (
            TalosconfigImport(Clock.System, Dispatchers.IO).read(TalosconfigText(SecretValue(File(path).readText()))) as Outcome.Success
            ).value
        val context = preview.contexts.first { it.name == preview.currentContext }
        val credentials = checkNotNull(context.credentials)
        println("context ${context.name}: roles ${context.roles.names}")

        // The roles poctos records for the cluster: the certificate's, or os:admin to see Talos refuse by itself.
        for (recorded in listOf(context.roles, TalosRoles(setOf(TalosRole.ADMIN))).distinct()) {
            val cluster = Fixtures.cluster(endpoints = context.endpoints, nodes = context.nodes, roles = recorded)
                .copy(caPem = credentials.caPem)
            val gateway = TalosSessionFactory(Dispatchers.IO)
            val factory = ClusterSessionFactory { stored, _ ->
                gateway.create(stored) { Outcome.Success(VaultSecret.TalosIdentity(credentials.certificatePem, credentials.privateKeyPem)) }
            }
            val repository = FakeClusterRepository(listOf(cluster))
            val sessions = DefaultClusterSessions(factory, repository, FakeCredentialVault(), CheckLocalNetwork(FakeLocalNetworkAccess()))
                .apply { resume() }
            try {
                val session = (sessions.open(cluster.id) as Outcome.Success).value
                val members = (session.members(null) as Outcome.Success).value
                val versions: Map<String, TalosVersion> = members.map { it.node }.distinct()
                    .associateWith { (session.version(it) as Outcome.Success).value }
                val refusal = LiveWriteGuard.refusal(versions)
                assumeTrue("no write sent: $refusal", refusal == null)

                val window = WriteWindow(TimeSource.Monotonic)
                val reauth = FakeReauth()
                val log = FakeActionLog()
                val plan = PlanMachineWrite(repository, sessions, window, log, Clock.System)
                val send = SendMachineWrite(repository, sessions, window, log, Clock.System, SequentialIds())
                val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(cluster.id)) as Outcome.Success).value
                assertIs<OpenWriteWindow.Result.Opened>(OpenWriteWindow(window, reauth)(cluster.id, proof))

                val controlPlanes = members.count { it.machineType.isControlPlane }
                for (member in members) {
                    val shown = WriteTarget(member.node, member.hostname, controlPlane = true)
                    for (action in listOf(MachineAction.Reboot, MachineAction.Shutdown)) {
                        val planned = plan(cluster.id, shown, action.kind)
                        val certificateAllows = context.roles.allows(action.kind)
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
