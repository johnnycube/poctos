package io.github.johnnycube.poctos.data.talos

import cosi.resource.Spec
import dev.talos.api.machine.RebootRequest
import dev.talos.api.machine.ShutdownRequest
import io.github.johnnycube.poctos.data.talos.writes.TalosWriteChannels
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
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
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The writes through the real gate and the real gateway against a fake apid that answers them as a Talos node does
 * (`FakeWrites`): by the role in the client certificate, in container mode, and with an answer that never comes.
 */
class TalosWritesTest {
    private val pki = TestPki()
    private val apid = FakeApid(pki)
    private val writes = FakeWrites()
    private val time = TestTime()
    private val reauth = FakeReauth()
    private val clusters = FakeClusterRepository()
    private val authority = TestWriteAuthority(time, verifier = reauth, clusters = clusters)
    private val window = authority.window
    private val log = FakeActionLog()
    private val node = "10.20.0.21"
    private val target = WriteTarget(node, "talos-worker-1", controlPlane = false)

    /** Holds an answer until the test ends. */
    private val hold = CountDownLatch(1)

    init {
        apid.writes(writes)
        // The gate asks the node who it is right before the send: it is the machine confirmed.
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
        Fixtures.cluster(
            id = id,
            name = id,
            endpoints = listOf(apid.endpoint),
            roles = Fixtures.roles(stored),
        ).trusting(TestPki.pem(pki.ca))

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
        val gateway = TalosSessionFactory(Dispatchers.IO, TalosWriteChannels.forTests(window), callTimeout)
        val factory = ClusterSessionFactory { cluster, _ -> gateway.create(cluster) { Outcome.Success(identity(*certificateRoles)) } }
        return DefaultClusterSessions(
            factory,
            FakeClusterRepository(clusters),
            FakeCredentialVault(),
            CheckLocalNetwork(FakeLocalNetworkAccess()),
        )
            .apply { resume() }
    }

    private suspend fun openWindow(cluster: ClusterId) {
        val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(cluster)) as Outcome.Success).value
        assertIs<OpenWriteWindow.Result.Opened>(authority.openWriteWindow(cluster, proof))
    }

    private suspend fun send(
        stored: TalosRole,
        certificateRoles: Array<String>,
        action: MachineAction,
        callTimeout: Duration = 5.seconds,
    ): WriteResult {
        val cluster = cluster("lab", stored).also { clusters.save(it) }
        val sessions = sessions(listOf(cluster), *certificateRoles, callTimeout = callTimeout)
        openWindow(cluster.id)
        return try {
            authority.sendMachineWrite(clusters, sessions, log, SeenLeaving(), time, SequentialIds())(
                cluster.id,
                target,
                action,
                typed(cluster.id, target, action),
            )
        } finally {
            sessions.disposeAll()
        }
    }

    @Test
    fun anAdminRebootIsSentOnceToTheNamedNodeWithTheDefaults() = runBlocking<Unit> {
        val result = send(TalosRole.ADMIN, arrayOf("os:admin"), MachineAction.Reboot)
        val received = writes.received.single()
        assertEquals(WriteResult.Accepted(received.actorId!!), result)
        assertEquals(FakeWrites.REBOOT, received.method)
        assertEquals(node, received.node)
        assertEquals(RebootRequest(mode = RebootRequest.Mode.DEFAULT), received.request)
        assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.ACCEPTED), log.all.map { it.outcome })
        assertEquals(received.actorId, log.all.last().detail)
    }

    @Test
    fun anOperatorShutsDownWithoutForce() = runBlocking<Unit> {
        val result = send(TalosRole.OPERATOR, arrayOf("os:operator"), MachineAction.Shutdown)
        assertIs<WriteResult.Accepted>(result)
        assertEquals(ShutdownRequest(force = false), writes.received.single().request)
    }

    @Test
    fun theNodeRefusesARoleTheCertificateDoesNotHave() = runBlocking<Unit> {
        // Stored as admin, but the certificate says reader: the node decides, and says no before it acts.
        val result = send(TalosRole.ADMIN, arrayOf("os:reader"), MachineAction.Reboot)
        assertIs<TalosFailure.PermissionDenied>(assertIs<WriteResult.Refused>(result).failure)
        assertTrue(writes.received.isEmpty())
        assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.REFUSED), log.all.map { it.outcome })
        assertEquals("PERMISSION_DENIED", log.all.last().detail)
    }

    @Test
    fun aReaderNeverReachesTheNode() = runBlocking<Unit> {
        val result = send(TalosRole.READER, arrayOf("os:reader"), MachineAction.Reboot)
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_ALLOWED), result)
        assertTrue(apid.requests.isEmpty())
    }

    @Test
    fun aNodeInContainerModeRefuses() = runBlocking<Unit> {
        apid.writes(FakeWrites(containerMode = true))
        val result = send(TalosRole.ADMIN, arrayOf("os:admin"), MachineAction.Reboot)
        assertEquals("FAILED_PRECONDITION", assertIs<TalosFailure.Server>(assertIs<WriteResult.Refused>(result).failure).status)
    }

    @Test
    fun aStatusThatSaysNothingAboutTheWriteIsUnknown() = runBlocking<Unit> {
        apid.on(FakeWrites.REBOOT) { FakeApid.status(13, "internal") }
        val result = send(TalosRole.ADMIN, arrayOf("os:admin"), MachineAction.Reboot)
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
        val result = send(
            TalosRole.ADMIN,
            arrayOf("os:admin"),
            MachineAction.Reboot,
            callTimeout = 1.seconds,
        )
        assertEquals(WriteResult.Unknown("NO_ANSWER"), result)
        assertEquals(1, calls)
    }

    /** Tickets minted by the real gate in front of a session that keeps them, to hand to the real adapter. */
    private suspend fun keptTicket(cluster: TalosCluster): WriteTicket {
        // The demo homelab's machines, so the gate finds the target the node says it is.
        val fakes = FakeClusterSessions { _, session -> DemoTalos.homelabMachines().forEach { session.machines[it.member.node] = it } }
        fakes.session(cluster.id).writes.keepTickets = true
        // A kept ticket is logged as unknown; the next one names that attempt, as the sheet would, through any registration.
        val unknown = log.all.lastOrNull { it.ca == cluster.caFingerprint && it.node == target.node && it.outcome == ActionOutcome.UNKNOWN }
        val confirmation = typed(cluster.id, target, MachineAction.Reboot, acknowledgedUnknown = unknown?.attempt)
        clusters.save(cluster)
        authority.sendMachineWrite(
            clusters,
            fakes,
            log,
            SeenLeaving(),
            time,
            SequentialIds(),
        )(cluster.id, target, MachineAction.Reboot, confirmation)
        return fakes.session(cluster.id).writes.kept.single()
    }

    /** The real gateway, its write channel built with [window] as the app's graph builds it with the graph's one window. */
    private suspend fun gateway(cluster: TalosCluster, authority: WriteWindow = window): ManagedClusterSession {
        val created = TalosSessionFactory(Dispatchers.IO, TalosWriteChannels.forTests(authority), 5.seconds).create(cluster) {
            Outcome.Success(identity("os:admin"))
        }
        return (created as Outcome.Success).value
    }

    @Test
    fun aTicketIsSentOnce() = runBlocking<Unit> {
        val lab = cluster("lab", TalosRole.ADMIN).also { clusters.save(it) }
        openWindow(lab.id)
        val ticket = keptTicket(lab)
        gateway(lab).use { session ->
            assertIs<WriteResult.Accepted>(session.writes.send(ticket))
            assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), session.writes.send(ticket))
        }
        assertEquals(1, writes.received.size)
    }

    /**
     * A session of the ticket's cluster id whose client was built for other endpoints sends
     * nothing, decided by the endpoint talos-kmp names for the attempt; the ticket names the cluster the user confirmed,
     * not only its id. A client of the confirmed endpoints that trusts another CA is refused by the channel too: talos-kmp
     * names the trust of every attempt (`OutgoingWrite.trust`), and the check compares it with the confirmed CA.
     */
    @Test
    fun aClientOfAnotherServerSendsNothing() = runBlocking<Unit> {
        val lab = cluster("lab", TalosRole.ADMIN).also { clusters.save(it) }
        openWindow(lab.id)
        val moved = keptTicket(lab)
        gateway(lab.copy(endpoints = listOf("10.99.0.1"))).use {
            assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), it.writes.send(moved))
        }
        val otherCa = keptTicket(lab)
        gateway(lab.trusting(TestPki.pem(TestPki().ca))).use {
            assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), it.writes.send(otherCa))
        }
        clusters.save(lab)
        gateway(lab).use {
            assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), it.writes.send(moved), "and the ticket is spent")
        }
        assertTrue(apid.requests.isEmpty())
        // The cluster as confirmed sends.
        gateway(lab).use { assertIs<WriteResult.Accepted>(it.writes.send(keptTicket(lab))) }
    }

    /**
     * The channel reads the stored CA PEM as talos-kmp does: the SHA-256 of each certificate, in order. A write goes out
     * only when the two agree, so this holds the channel's reading to the library's, on a bundle of two certificates
     * written with a comment and CRLF line ends. A session that trusts only the first of the confirmed two sends nothing.
     */
    @Test
    fun aCaBundleIsReadAsTheLibraryReadsIt() = runBlocking<Unit> {
        val bundle = "# the lab's CA, and the next one\r\n" + (TestPki.pem(pki.ca) + TestPki.pem(TestPki().ca)).replace("\n", "\r\n")
        val lab = cluster("lab", TalosRole.ADMIN).trusting(bundle)
        clusters.save(lab)
        openWindow(lab.id)
        gateway(lab).use { assertIs<WriteResult.Accepted>(it.writes.send(keptTicket(lab))) }
        val first = keptTicket(lab)
        gateway(lab.trusting(TestPki.pem(pki.ca))).use {
            assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), it.writes.send(first))
        }
        assertEquals(1, writes.received.size)
    }

    /**
     * A cluster stored with its endpoints as a talosconfig may write them, `https://host:port/` or `host:port/`:
     * the import and the gateway read them with talos-kmp's parser, and the confirmed server reads them the same, so
     * the write goes out.
     */
    @Test
    fun aClusterWithEndpointsWrittenAsUrlsSends() = runBlocking<Unit> {
        listOf("https://${apid.endpoint}/", "${apid.endpoint}/").forEachIndexed { index, endpoint ->
            val cluster = cluster("lab$index", TalosRole.ADMIN).copy(endpoints = listOf(endpoint))
            clusters.save(cluster)
            openWindow(cluster.id)
            gateway(cluster).use { assertIs<WriteResult.Accepted>(it.writes.send(keptTicket(cluster)), endpoint) }
        }
        assertEquals(2, writes.received.size)
    }

    /** The window and the gateway leave out the same endpoints of a stored cluster, or its write would be refused. */
    @Test
    fun aClusterWithAnEndpointThatIsNoAddressSends() = runBlocking<Unit> {
        listOf(listOf("10.0.0.256", apid.endpoint), listOf(apid.endpoint, "10.0.0.256")).forEachIndexed { index, endpoints ->
            val cluster = cluster("old$index", TalosRole.ADMIN).copy(endpoints = endpoints)
            clusters.save(cluster)
            openWindow(cluster.id)
            gateway(cluster).use { assertIs<WriteResult.Accepted>(it.writes.send(keptTicket(cluster)), "$endpoints") }
        }
        assertEquals(2, writes.received.size)
    }

    @Test
    fun aTicketOfAnotherClusterIsRefusedAndSpent() = runBlocking<Unit> {
        val lab = cluster("lab", TalosRole.ADMIN).also { clusters.save(it) }
        val garage = cluster("garage", TalosRole.ADMIN)
        openWindow(lab.id)
        val ticket = keptTicket(lab)
        gateway(garage).use { assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), it.writes.send(ticket)) }
        gateway(lab).use { assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), it.writes.send(ticket)) }
        assertTrue(apid.requests.isEmpty())
    }

    /**
     * A second authority (a second window, built by a test fixture here, by Metro's generated
     * factory under a suppression in another) mints genuine tickets of its own. The gateway's write channel is
     * built with the app's one window and sends none of them, and none without a role or a confirmation that the window minted directly.
     */
    @Test
    fun aTicketOfASecondAuthoritySendsNothing() = runBlocking<Unit> {
        val lab = cluster("lab", TalosRole.ADMIN).also { clusters.save(it) }
        val secondReauth = FakeReauth()
        val second = TestWriteAuthority(time, verifier = secondReauth, clusters = FakeClusterRepository(listOf(lab)))
        val secondProof = (secondReauth.authenticate(ReauthPurpose.OpenWriteWindow(lab.id)) as Outcome.Success).value
        assertIs<OpenWriteWindow.Result.Opened>(second.openWriteWindow(lab.id, secondProof))
        val fakes = FakeClusterSessions { _, session -> DemoTalos.homelabMachines().forEach { session.machines[it.member.node] = it } }
        fakes.session(lab.id).writes.keepTickets = true
        second.sendMachineWrite(second.clusters, fakes, log, SeenLeaving(), time, SequentialIds())(
            lab.id,
            target,
            MachineAction.Reboot,
            typed(lab.id, target, MachineAction.Reboot),
        )
        val minted = fakes.session(lab.id).writes.kept.single()
        assertTrue(minted.issuedBy(second.window) && !minted.issuedBy(window))
        openWindow(lab.id)
        val forged = authority.ticket(lab.id, MachineWrite(node, MachineAction.Reboot))
        val forger = TestWriteAuthority(time).ticket(lab.id, MachineWrite(node, MachineAction.Reboot))
        gateway(lab).use { session ->
            assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), session.writes.send(minted))
            assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), session.writes.send(forger))
        }
        // Not spent by the refusal: the write channel asks the issuer before it takes the write, and a
        // ticket of another window is no business of the app's channel.
        assertTrue(apid.requests.isEmpty())
        // The same shape from the gateway's own window, its window open, is sent: the refusals above are the authority's.
        gateway(lab).use { assertIs<WriteResult.Accepted>(it.writes.send(forged)) }
    }

    /** The read-only factory of `MinifiedGatewayTest`'s probe has no write authority: its sessions send no ticket. */
    @Test
    fun aSessionWithoutAWriteAuthoritySendsNothing() = runBlocking<Unit> {
        val lab = cluster("lab", TalosRole.ADMIN).also { clusters.save(it) }
        openWindow(lab.id)
        val ticket = authority.ticket(lab.id, MachineWrite(node, MachineAction.Reboot))
        val readOnly = TalosSessionFactory.readOnly(Dispatchers.IO, 5.seconds).create(lab) { Outcome.Success(identity("os:admin")) }
        (readOnly as Outcome.Success).value.use { assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), it.writes.send(ticket)) }
        assertTrue(apid.requests.isEmpty())
    }

    /**
     * A full lock while the write's attempt waits for its TLS handshake (seen in the live test): the
     * session closes under it. talos-kmp ends the client's sockets at once, and the attempt, which never reached the point where
     * the request is written, is one that sent nothing: the channel answers NotSent(SESSION) within moments, well inside
     * the grace `SendMachineWrite` gives a closed session's sender, and long before the handshake would time out.
     */
    @Test
    fun aSessionClosedDuringTheHandshakeAnswersNothingSentWithinTheGrace() = runBlocking<Unit> {
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { silent ->
            val accepted = CopyOnWriteArrayList<Socket>()
            thread(isDaemon = true, name = "silent endpoint") {
                // Takes the connection and never answers its handshake.
                while (!silent.isClosed) runCatching { accepted += silent.accept() }
            }
            try {
                val endpoint = "127.0.0.1:${silent.localPort}"
                val lab = Fixtures.cluster(id = "lab", name = "lab", endpoints = listOf(endpoint), roles = Fixtures.roles(TalosRole.ADMIN))
                    .trusting(TestPki.pem(pki.ca))
                clusters.save(lab)
                openWindow(lab.id)
                val ticket = keptTicket(lab)
                val session = gateway(lab)
                val dialled = accepted.size
                val result = async(Dispatchers.IO) { session.writes.send(ticket) }
                withTimeout(4.seconds) { while (accepted.size == dialled) delay(10) }
                val closedAt = TimeSource.Monotonic.markNow()
                session.close()
                assertEquals(WriteResult.NotSent(NotSentReason.SESSION), result.await())
                val answeredAfter = closedAt.elapsedNow()
                assertTrue(answeredAfter < SendMachineWrite.CLOSED_ANSWER_GRACE / 2, "answered $answeredAfter after the close")
            } finally {
                accepted.forEach(Socket::close)
            }
        }
    }

    @Test
    fun aTicketAfterALockOrAClosedWindowOrItsTimeIsRefused() = runBlocking<Unit> {
        val lab = cluster("lab", TalosRole.ADMIN).also { clusters.save(it) }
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
