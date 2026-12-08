package io.github.johnnycube.poctos.data.talos

import cosi.resource.Spec
import dev.talos.api.machine.RebootRequest
import dev.talos.api.machine.ShutdownRequest
import dev.talos.api.machine.UpgradeRequest
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.session.DefaultClusterSessions
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The writes through the real gate and the real gateway against a fake apid that answers them as a Talos node does
 * (`FakeWrites`): by the role in the client certificate, in container mode, and with an answer that never comes.
 */
class TalosWritesTest {
    private val pki = TestPki()
    private val apid = FakeApid(pki)
    private val writes = FakeWrites()
    private val time = TestTime()
    private val window = WriteWindow(time)
    private val reauth = FakeReauth()
    private val log = FakeActionLog()
    private val node = "10.20.0.21"
    private val target = WriteTarget(node, "talos-worker-1", controlPlane = false)
    private val image = "ghcr.io/siderolabs/installer:v1.14.8"

    /** Holds an answer until the test ends. */
    private val hold = CountDownLatch(1)

    init {
        apid.writes(writes)
        // The gate asks the node who it is right before the send (review R2-4): it is the machine confirmed.
        apid.cosi(
            listOf(
                FakeApid.cosiResource("network", "HostnameStatuses.net.talos.dev", "hostname", ByteArray(0))
                    .let { it.copy(spec = Spec(yaml_spec = "hostname: talos-worker-1\ndomainname: \"\"\n")) },
                FakeApid.cosiResource("config", "MachineTypes.config.talos.dev", "machine-type", ByteArray(0))
                    .let { it.copy(spec = Spec(yaml_spec = "worker\n")) },
            ),
        )
    }

    @AfterTest
    fun stop() {
        hold.countDown()
        apid.close()
    }

    private fun cluster(id: String, stored: TalosRole) =
        Fixtures.cluster(id = id, name = id, endpoints = listOf(apid.endpoint), roles = Fixtures.roles(stored)).copy(caPem = TestPki.pem(pki.ca))

    private fun identity(vararg roles: String): VaultSecret.TalosIdentity {
        val (keys, certificate) = pki.client(*roles)
        return VaultSecret.TalosIdentity(TestPki.pem(certificate), SecretValue(TestPki.goEd25519KeyPem(keys)))
    }

    /** The real session registry in front of the gateway, with a client certificate of [certificateRoles]. */
    private suspend fun sessions(
        clusters: List<TalosCluster>,
        vararg certificateRoles: String,
        callTimeout: Duration = 5.seconds,
    ): ClusterSessions {
        val gateway = TalosSessionFactory(Dispatchers.IO, callTimeout)
        val factory = ClusterSessionFactory { cluster, _ -> gateway.create(cluster) { Outcome.Success(identity(*certificateRoles)) } }
        return DefaultClusterSessions(factory, FakeClusterRepository(clusters), FakeCredentialVault(), CheckLocalNetwork(FakeLocalNetworkAccess()))
            .apply { resume() }
    }

    private suspend fun openWindow(cluster: ClusterId) {
        val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(cluster)) as Outcome.Success).value
        assertIs<OpenWriteWindow.Result.Opened>(OpenWriteWindow(window, reauth)(cluster, proof))
    }

    private suspend fun send(
        stored: TalosRole,
        certificateRoles: Array<String>,
        action: MachineAction,
        confirmation: Confirmation,
        callTimeout: Duration = 5.seconds,
    ): WriteResult {
        val cluster = cluster("lab", stored)
        val sessions = sessions(listOf(cluster), *certificateRoles, callTimeout = callTimeout)
        openWindow(cluster.id)
        return try {
            SendMachineWrite(FakeClusterRepository(listOf(cluster)), sessions, window, log, time, SequentialIds())(cluster.id, target, action, confirmation)
        } finally {
            sessions.disposeAll()
        }
    }

    @Test
    fun anAdminRebootIsSentOnceToTheNamedNodeWithTheDefaults() = runBlocking<Unit> {
        val result = send(TalosRole.ADMIN, arrayOf("os:admin"), MachineAction.Reboot, Confirmation.Held())
        val received = writes.received.single()
        assertEquals(WriteResult.Accepted(received.actorId!!, ""), result)
        assertEquals(FakeWrites.REBOOT, received.method)
        assertEquals(node, received.node)
        assertEquals(RebootRequest(mode = RebootRequest.Mode.DEFAULT), received.request)
        assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.ACCEPTED), log.all.map { it.outcome })
        assertEquals(received.actorId, log.all.last().detail)
    }

    @Test
    fun anOperatorShutsDownWithoutForce() = runBlocking<Unit> {
        val result = send(TalosRole.OPERATOR, arrayOf("os:operator"), MachineAction.Shutdown, Confirmation.Typed("talos-worker-1"))
        assertIs<WriteResult.Accepted>(result)
        assertEquals(ShutdownRequest(force = false), writes.received.single().request)
    }

    @Test
    fun anAdminUpgradeSendsTheImageAndNothingElse() = runBlocking<Unit> {
        val result = send(TalosRole.ADMIN, arrayOf("os:admin"), MachineAction.Upgrade(image), Confirmation.Typed("talos-worker-1"))
        assertEquals("Upgrade request received", assertIs<WriteResult.Accepted>(result).ack)
        assertEquals(
            UpgradeRequest(image = image, preserve = false, stage = false, force = false, reboot_mode = UpgradeRequest.RebootMode.DEFAULT),
            writes.received.single().request,
        )
    }

    @Test
    fun theNodeRefusesARoleTheCertificateDoesNotHave() = runBlocking<Unit> {
        // Stored as admin, but the certificate says operator: the node decides, and says no before it acts.
        val result = send(TalosRole.ADMIN, arrayOf("os:operator"), MachineAction.Upgrade(image), Confirmation.Typed("talos-worker-1"))
        assertIs<TalosFailure.PermissionDenied>(assertIs<WriteResult.Refused>(result).failure)
        assertTrue(writes.received.isEmpty())
        assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.REFUSED), log.all.map { it.outcome })
        assertEquals("PERMISSION_DENIED", log.all.last().detail)
    }

    @Test
    fun aReaderNeverReachesTheNode() = runBlocking<Unit> {
        val result = send(TalosRole.READER, arrayOf("os:reader"), MachineAction.Reboot, Confirmation.Held())
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_ALLOWED), result)
        assertTrue(apid.requests.isEmpty())
    }

    @Test
    fun aNodeInContainerModeRefuses() = runBlocking<Unit> {
        apid.writes(FakeWrites(containerMode = true))
        val result = send(TalosRole.ADMIN, arrayOf("os:admin"), MachineAction.Reboot, Confirmation.Held())
        assertEquals("FAILED_PRECONDITION", assertIs<TalosFailure.Server>(assertIs<WriteResult.Refused>(result).failure).status)
    }

    @Test
    fun aStatusThatSaysNothingAboutTheWriteIsUnknown() = runBlocking<Unit> {
        apid.on(FakeWrites.REBOOT) { FakeApid.status(13, "internal") }
        val result = send(TalosRole.ADMIN, arrayOf("os:admin"), MachineAction.Reboot, Confirmation.Held())
        assertEquals(WriteResult.Unknown("INTERNAL"), result)
        assertEquals(ActionOutcome.UNKNOWN to "INTERNAL", log.all.last().let { it.outcome to it.detail })
    }

    @Test
    fun anAnswerThatNeverComesIsUnknownAndNotRepeated() = runBlocking<Unit> {
        var calls = 0
        apid.on(FakeWrites.REBOOT) {
            calls++
            hold.await(30, TimeUnit.SECONDS)
            FakeApid.status(0, "")
        }
        val result = send(TalosRole.ADMIN, arrayOf("os:admin"), MachineAction.Reboot, Confirmation.Held(), callTimeout = 1.seconds)
        assertEquals(WriteResult.Unknown("NO_ANSWER"), result)
        assertEquals(1, calls)
    }

    /** Tickets minted by the real gate in front of a session that keeps them, to hand to the real adapter. */
    private suspend fun keptTicket(cluster: TalosCluster): WriteTicket {
        // The demo homelab's machines, so the gate finds the target the node says it is.
        val fakes = FakeClusterSessions { _, session -> DemoTalos.homelabMachines().forEach { session.machines[it.member.node] = it } }
        fakes.session(cluster.id).writes.keepTickets = true
        // A kept ticket is logged as unknown; the next one names that attempt, as the sheet would.
        val unknown = log.all.lastOrNull { it.cluster == cluster.id && it.node == target.node && it.outcome == ActionOutcome.UNKNOWN }
        val confirmation = Confirmation.Held(acknowledgedUnknown = unknown?.attempt)
        SendMachineWrite(FakeClusterRepository(listOf(cluster)), fakes, window, log, time, SequentialIds())(cluster.id, target, MachineAction.Reboot, confirmation)
        return fakes.session(cluster.id).writes.kept.single()
    }

    private suspend fun gateway(cluster: TalosCluster): ManagedClusterSession =
        (TalosSessionFactory(Dispatchers.IO, 5.seconds).create(cluster) { Outcome.Success(identity("os:admin")) } as Outcome.Success).value

    @Test
    fun aTicketIsSentOnce() = runBlocking<Unit> {
        val lab = cluster("lab", TalosRole.ADMIN)
        openWindow(lab.id)
        val ticket = keptTicket(lab)
        gateway(lab).use { session ->
            assertIs<WriteResult.Accepted>(session.writes.send(ticket))
            assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), session.writes.send(ticket))
        }
        assertEquals(1, writes.received.size)
    }

    @Test
    fun aTicketOfAnotherClusterIsRefusedAndSpent() = runBlocking<Unit> {
        val lab = cluster("lab", TalosRole.ADMIN)
        val edge = cluster("edge", TalosRole.ADMIN)
        openWindow(lab.id)
        val ticket = keptTicket(lab)
        gateway(edge).use { assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), it.writes.send(ticket)) }
        gateway(lab).use { assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), it.writes.send(ticket)) }
        assertTrue(apid.requests.isEmpty())
    }

    @Test
    fun aTicketAfterALockOrAClosedWindowOrItsTimeIsRefused() = runBlocking<Unit> {
        val lab = cluster("lab", TalosRole.ADMIN)
        gateway(lab).use { session ->
            openWindow(lab.id)
            val locked = keptTicket(lab)
            window.closeAll()
            openWindow(lab.id)
            assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), session.writes.send(locked))

            val closed = keptTicket(lab)
            window.close(lab.id)
            openWindow(lab.id)
            assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), session.writes.send(closed))

            val late = keptTicket(lab)
            time.advanceBy(WriteWindow.TICKET_LIFETIME)
            assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), session.writes.send(late))
        }
        assertTrue(apid.requests.isEmpty())
    }
}

private inline fun <T> ManagedClusterSession.use(block: (ManagedClusterSession) -> T): T = try {
    block(this)
} finally {
    close()
}
