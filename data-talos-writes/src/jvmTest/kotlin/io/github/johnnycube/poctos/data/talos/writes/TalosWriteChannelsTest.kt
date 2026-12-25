package io.github.johnnycube.poctos.data.talos.writes

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.poctos.domain.write.WriteWindow
import io.github.johnnycube.taloskmp.client.TalosClient
import io.github.johnnycube.taloskmp.client.TalosEndpoint
import io.github.johnnycube.taloskmp.client.TalosException
import io.github.johnnycube.taloskmp.client.TalosFenceRefusedException
import io.github.johnnycube.taloskmp.testing.FakeTalosClient
import io.github.johnnycube.taloskmp.writes.ConnectionTrust
import io.github.johnnycube.taloskmp.writes.OutgoingWrite
import io.github.johnnycube.taloskmp.writes.RebootMode
import io.github.johnnycube.taloskmp.writes.TrustKind
import io.github.johnnycube.taloskmp.writes.WriteAccepted
import io.github.johnnycube.taloskmp.writes.WriteAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.security.MessageDigest
import java.util.Base64
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The write channel's checks, on a client whose writer asks the channel's check before every
 * endpoint attempt, as talos-kmp's does, and records what it let through: a ticket of the graph's window for the confirmed
 * cluster is sent once; a ticket of a second window and a ticket for another cluster id send nothing and never reach the
 * client; an attempt to an endpoint the user did not confirm (`SERVER_CHANGED`), an attempt that is not the confirmed
 * write, and a ticket that lapsed between two endpoint attempts send nothing.
 */
class TalosWriteChannelsTest {
    private val time = TestTime()
    private val reauth = FakeReauth()
    private val lab = Fixtures.cluster(
        id = "lab",
        endpoints = listOf("10.0.0.10", "cp-2.lab:50000"),
        roles = Fixtures.roles(TalosRole.ADMIN),
    )
    private val urls =
        Fixtures.cluster(id = "urls", endpoints = listOf("https://cp-1.lab/", "cp-2.lab:50000/"), roles = Fixtures.roles(TalosRole.ADMIN))
    private val clusters = FakeClusterRepository(listOf(lab, urls))
    private val authority = TestWriteAuthority(time, verifier = reauth, clusters = clusters)
    private val channels = TalosWriteChannels.forTests(authority.window)
    private val reboot = MachineWrite("10.0.0.21", MachineAction.Reboot)

    /**
     * A client that writes as talos-kmp's does (`FakeTalosClient`, which talos-kmp holds to its own writer): the check before
     * each endpoint attempt, the next endpoint only after one not reached. It reports the fixtures' CA PEM, one certificate.
     */
    private val talos = client()

    /** What left, after the check said yes. */
    private val calls: List<String>
        get() = talos.sent.map { "${it.action.name.lowercase()}(${it.node}) at ${it.endpoint}" }

    private fun client() = FakeTalosClient(listOf("10.0.0.10:50000", "cp-2.lab:50000")).apply {
        trust = ConnectionTrust(TrustKind.CUSTOM_CA, listOf(digest(FIXTURE_CA)))
        onSent = { WriteAccepted("actor-1") }
    }

    private class FakeConnection(private val talos: TalosClient) : WriteConnection {
        var reads = 0

        /** Runs when the channel takes the client: the time a real session may take to hand it over. */
        var opening: () -> Unit = {}
        override val closed = MutableStateFlow(false)
        override val client: TalosClient get() = talos.also { reads++ }.also { opening() }
        override fun failure(error: TalosException): TalosFailure = TalosFailure.Unreachable("mapped: ${error.message}")
    }

    private suspend fun open() {
        val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(lab.id)) as Outcome.Success).value
        assertIs<OpenWriteWindow.Result.Opened>(authority.openWriteWindow(lab.id, proof))
    }

    private suspend fun ticket(): WriteTicket {
        open()
        return authority.ticket(lab.id, reboot)
    }

    private suspend fun send(ticket: WriteTicket, connection: WriteConnection = FakeConnection(talos), cluster: ClusterId = lab.id) =
        channels.forCluster(cluster, connection).send(ticket)

    @Test
    fun aTicketOfTheGraphsWindowToTheConfirmedClusterIsSent() = runTest {
        assertEquals(WriteResult.Accepted("actor-1"), send(ticket()))
        assertEquals(listOf("reboot(10.0.0.21) at 10.0.0.10:50000"), calls)
        // The next endpoint, when the first cannot be reached, is the same cluster.
        talos.unreachable = setOf("10.0.0.10:50000")
        assertIs<WriteResult.Accepted>(send(ticket()))
        assertEquals("reboot(10.0.0.21) at cp-2.lab:50000", calls.last())
    }

    /** The domain asks such a machine who it is and never gets here; the channel refuses all the same, and the ticket is spent. */
    @Test
    fun aMachineThatCannotBeNamedIsNotSentAnything() = runTest {
        for (node in listOf("", "knöten", "10.0.0.21,10.0.0.22")) {
            open()
            val ticket = authority.ticket(lab.id, MachineWrite(node, MachineAction.Reboot))
            val connection = FakeConnection(talos)
            assertEquals(WriteResult.NotSent(NotSentReason.UNVERIFIED, TalosFailure.UnaskableNode), send(ticket, connection), node)
            assertEquals(0, connection.reads, "refused before the client is read")
            assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket), "and the ticket is spent")
        }
        assertTrue(calls.isEmpty())
    }

    @Test
    fun aTicketOfASecondWindowSendsNothing() = runTest {
        val secondReauth = FakeReauth()
        val second = TestWriteAuthority(time, verifier = secondReauth, clusters = clusters)
        val secondProof = (secondReauth.authenticate(ReauthPurpose.OpenWriteWindow(lab.id)) as Outcome.Success).value
        assertIs<OpenWriteWindow.Result.Opened>(second.openWriteWindow(lab.id, secondProof))
        open()
        val foreign = second.ticket(lab.id, reboot)
        val connection = FakeConnection(talos)
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(foreign, connection))
        assertEquals(0, connection.reads, "refused before the client is read")
        assertTrue(calls.isEmpty())
        assertTrue(channels.sendsOnlyTicketsOf(authority.window) && !channels.sendsOnlyTicketsOf(second.window))
    }

    /**
     * A breach to refuse: the gateway pairs the ticket's cluster id with a client of another cluster. The library names
     * the endpoint of each attempt, so the client's own endpoint is what is compared, not a report.
     */
    @Test
    fun aClientOfAnotherClusterSendsNothing() = runTest {
        talos.endpoints = listOf("10.0.0.99:50000")
        val moved = ticket()
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(moved))
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(moved), "and the ticket is spent")
        // A client that tries a confirmed endpoint first and another one next: the second attempt is refused.
        talos.endpoints = listOf("10.0.0.10:50000", "10.0.0.99:50000")
        talos.unreachable = setOf("10.0.0.10:50000")
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(ticket()))
        assertTrue(calls.isEmpty())
    }

    /**
     * A cluster whose stored endpoints read as a talosconfig may write them, `https://host/` and `host:port/`,
     * as the import and the gateway accept them: the ticket's server reads them the same, so the write goes out to
     * the endpoints talos-kmp names for them, `https://host/` at 443.
     */
    @Test
    fun aClusterWithEndpointsWrittenAsUrlsSends() = runTest {
        suspend fun urlTicket(): WriteTicket {
            val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(urls.id)) as Outcome.Success).value
            assertIs<OpenWriteWindow.Result.Opened>(authority.openWriteWindow(urls.id, proof))
            return authority.ticket(urls.id, reboot)
        }
        talos.endpoints = urls.endpoints.map { TalosEndpoint.parse(it).toString() }
        assertEquals(WriteResult.Accepted("actor-1"), send(urlTicket(), cluster = urls.id))
        talos.endpoints = listOf("cp-3.lab:50000")
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(urlTicket(), cluster = urls.id))
        // talos-kmp 0.3 dialled https://cp-1.lab/ at 50000; 0.4.0 dials it at 443, and only that is confirmed.
        talos.endpoints = listOf("cp-1.lab:50000")
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(urlTicket(), cluster = urls.id))
        assertEquals(listOf("reboot(10.0.0.21) at cp-1.lab:443"), calls)
    }

    /**
     * The domain reads a stored endpoint as talos-kmp does, and the library names an attempt's endpoint by its
     * `TalosEndpoint`: the two readings must agree, or a confirmed cluster could not be written to.
     * The domain keeps its own copy because it has no library; this holds the copy to the library's parser.
     */
    @Test
    fun theTicketsReadingOfAnEndpointIsTheLibrarys() = runTest {
        val forms = listOf(
            "10.0.0.10", "10.0.0.10:50001", "CP-1.Lab", "cp-1.lab:50000", "https://cp-1.lab/", "cp-1.lab:50000//", "fd00::1",
            "[FD00::1]", "[fd00::1]:6443", "https://[fd00::1]/", "cp_1.lab:50001", " cp-1.lab ", "https://cp-1.lab:8443",
            "https://cp-1.lab:50000/", "https://fd00::1",
        )
        forms.forEach { form ->
            val stored = Fixtures.cluster(id = "form", endpoints = listOf(form), roles = Fixtures.roles(TalosRole.ADMIN))
            clusters.save(stored)
            val server = TestWriteAuthority(time, clusters = clusters).ticket(stored.id, reboot).server
            val dialled = TalosEndpoint.parse(form).toString()
            assertTrue(server.admits(dialled), "$form, dialled as $dialled")
            assertTrue(server.admits(dialled.uppercase()), "$form, in capitals")
        }
    }

    /**
     * What leaves must be the confirmed write: another node, another action, a power cycle or force is refused at the
     * check. Reboot and shutdown differ in the reboot mode too, which only a reboot has, so this test stays green for a
     * check that does not look at the action; WriterBytecodeTest holds that it does. Every action the library gets later,
     * its upgrade for example, is tried here too.
     */
    @Test
    fun anAttemptThatIsNotTheConfirmedWriteSendsNothing() = runTest {
        talos.rewrite = { it.with(node = "10.0.0.22") }
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket()))
        talos.rewrite = { it.with(rebootMode = RebootMode.POWERCYCLE) }
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket()))
        talos.rewrite = { it.with(force = true) }
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), sendShutdown())

        assertTrue(WriteAction.entries.size > 1)
        WriteAction.entries.forEach { other ->
            talos.rewrite = { it.with(action = other, rebootMode = RebootMode.DEFAULT.takeIf { other == WriteAction.REBOOT }) }
            if (other != WriteAction.REBOOT) {
                assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket()), "$other for a reboot")
            }
            if (other != WriteAction.SHUTDOWN) {
                assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), sendShutdown(), "$other for a shutdown")
            }
        }
        assertTrue(calls.isEmpty())
    }

    private fun OutgoingWrite.with(
        action: WriteAction = this.action,
        node: String = this.node,
        rebootMode: RebootMode? = this.rebootMode,
        force: Boolean = this.force,
    ) = OutgoingWrite(action, node, endpoint, trust, rebootMode, force, attempt)

    /**
     * The check is asked before every endpoint attempt: a window that closes, a lock, or the ticket's time running out
     * while the first endpoint fails stops the next, and says the confirmation lapsed, not that the ticket was refused.
     */
    @Test
    fun aTicketThatLapsesBetweenTwoEndpointsSendsNothing() = runTest {
        talos.unreachable = setOf("10.0.0.10:50000")
        talos.onUnreachable = { authority.window.close(lab.id) }
        assertEquals(WriteResult.NotSent(NotSentReason.LAPSED), send(ticket()))
        talos.onUnreachable = { authority.window.closeAll() }
        assertEquals(WriteResult.NotSent(NotSentReason.LAPSED), send(ticket()))
        talos.onUnreachable = { time.advanceBy(WriteWindow.TICKET_LIFETIME) }
        assertEquals(WriteResult.NotSent(NotSentReason.LAPSED), send(ticket()))
        assertTrue(calls.isEmpty())
    }

    /** The channel's own word on it, whatever the domain checked before: a ticket of a removed cluster is worth nothing. */
    @Test
    fun aTicketOfAClusterThatWasRemovedSendsNothing() = runTest {
        val ticket = ticket()
        val sessions = FakeClusterSessions()
        RemoveCluster(clusters, FakeCredentialVault(), sessions, authority.window)(lab.id)
        val connection = FakeConnection(talos)
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket, connection))
        assertEquals(0, connection.reads, "refused before the client is read")
        assertTrue(calls.isEmpty())
    }

    /**
     * The check says why it refused, and only a ticket that stopped holding is a lapse: after the channel took it, a
     * closed window, a lock and its run-out time note LAPSED; another write is a MISMATCH and another endpoint SERVER, also
     * when the ticket has lapsed too (the server first, then the write, then the ticket).
     */
    @Test
    fun theCheckNotesALapseApartFromAMismatchAndAnotherServer() = runTest {
        val attempt = OutgoingWrite(WriteAction.REBOOT, reboot.node, "10.0.0.10:50000", talos.trust, RebootMode.DEFAULT, false, 1)
        val shutdown = OutgoingWrite(WriteAction.SHUTDOWN, reboot.node, "10.0.0.10:50000", talos.trust, null, false, 1)
        val elsewhere = OutgoingWrite(WriteAction.REBOOT, reboot.node, "10.9.9.9:50000", talos.trust, RebootMode.DEFAULT, false, 1)
        suspend fun taken(): WriteTicket = ticket().also { assertEquals(reboot, it.takeSend()) }
        fun refusal(ticket: WriteTicket, write: OutgoingWrite = attempt): TicketCheck.Refusal? =
            TicketCheck(ticket, reboot).let { check -> if (check.allows(write)) null else check.refusal }

        assertEquals(null, refusal(taken()))
        assertEquals(TicketCheck.Refusal.MISMATCH, refusal(taken(), shutdown))
        assertEquals(TicketCheck.Refusal.SERVER, refusal(taken(), elsewhere))

        val closed = taken()
        authority.window.close(lab.id)
        assertEquals(TicketCheck.Refusal.LAPSED, refusal(closed))
        assertEquals(TicketCheck.Refusal.MISMATCH, refusal(closed, shutdown), "a mismatch is said first")
        assertEquals(TicketCheck.Refusal.SERVER, refusal(closed, elsewhere))

        val locked = taken()
        authority.window.closeAll()
        assertEquals(TicketCheck.Refusal.LAPSED, refusal(locked))

        val late = taken()
        time.advanceBy(WriteWindow.TICKET_LIFETIME)
        assertEquals(TicketCheck.Refusal.LAPSED, refusal(late))
    }

    @Test
    fun aTicketForAnotherClusterIdGoesNowhere() = runTest {
        val connection = FakeConnection(talos)
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket(), connection, ClusterId("garage")))
        assertEquals(0, connection.reads)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun aTicketIsTakenOnceAndNotAfterTheWindowClosed() = runTest {
        val once = ticket()
        assertIs<WriteResult.Accepted>(send(once))
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(once))
        val closed = ticket()
        authority.window.close(lab.id)
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(closed))
        assertEquals(1, calls.size)
    }

    @Test
    fun theGatewaysMappingNamesAFailureAndAnUnknownOutcomeStaysUnknown() = runTest {
        talos.onSent = { throw TalosException.Unavailable("down") }
        assertEquals(WriteResult.Refused(TalosFailure.Unreachable("mapped: down")), send(ticket()))
        talos.onSent = { throw TalosException.UnknownOutcome(null, "lost") }
        assertEquals(WriteResult.Unknown("NO_ANSWER"), send(ticket()))
    }

    /**
     * talos-kmp's path guard refusing a request (`TalosFenceRefusedException`) is a fault of the library, with nothing
     * sent: no retry, and the action log says LIBRARY_REFUSED.
     */
    @Test
    fun theLibrarysOwnRefusalIsAFaultOfTheLibrary() = runTest {
        talos.onSent = { throw TalosFenceRefusedException(REFUSED_PATH) }
        val result = send(ticket())
        assertEquals(WriteResult.Refused(LIBRARY_REFUSED, LIBRARY_REFUSED_DETAIL), result)
        assertTrue((LIBRARY_REFUSED as TalosFailure.Unexpected).message.contains("fault of the library"), "$result")
        assertEquals(1, calls.size, "asked once, not again")
    }

    /**
     * Any other `IllegalStateException` is no proof that nothing left: the channel does not catch it, and the domain's
     * send makes it an unknown outcome (`EXCEPTION`).
     */
    @Test
    fun anotherIllegalStateIsNotTakenForNothingSent() = runTest {
        talos.onSent = { throw IllegalStateException("something else") }
        val ticket = ticket()
        assertFailsWith<IllegalStateException> { send(ticket) }
    }

    /**
     * A write the session's close cut short (a lock, an eviction, a removal) ends, in talos-kmp, as `UnknownOutcome`:
     * the request may have left. The channel names the reason, `SESSION_CLOSED`.
     */
    @Test
    fun aWriteTheSessionsCloseCutShortIsAnUnknownOutcome() = runTest {
        val connection = FakeConnection(talos)
        talos.onSent = {
            connection.closed.value = true
            throw TalosException.UnknownOutcome(null, "the call to 10.0.0.10:50000 broke after the write may have left")
        }
        assertEquals(WriteResult.Unknown("SESSION_CLOSED"), send(ticket(), connection))
        assertEquals(1, calls.size)
    }

    /** A client the session closed before an attempt fails it as `ClientClosed`, an `Unavailable`, before the check: nothing was sent. */
    @Test
    fun aClientClosedBeforeAnAttemptSendsNothing() = runTest {
        val connection = FakeConnection(talos)
        connection.opening = {
            connection.closed.value = true
            talos.close()
        }
        assertEquals(WriteResult.NotSent(NotSentReason.SESSION), send(ticket(), connection))
        assertTrue(calls.isEmpty())
        // Unavailable from an open session is the gateway's failure, as before.
        val open = client().apply { onSent = { throw TalosException.Unavailable("down") } }
        assertEquals(WriteResult.Refused(TalosFailure.Unreachable("mapped: down")), send(ticket(), FakeConnection(open)))
    }

    /**
     * A cancellation that comes out of the call after the request left is rethrown as it is, never taken for "nothing was
     * sent": on the JVM it is an `IllegalStateException`, whose catch would have said so. The domain's send
     * then tells it from its own cancellation (`SENDER_CANCELLED`).
     */
    @Test
    fun aCancellationAfterTheRequestLeftIsRethrown() = runTest {
        talos.onSent = { throw CancellationException("the call was cancelled") }
        val ticket = ticket()
        val thrown = assertFailsWith<CancellationException> { send(ticket) }
        assertEquals("the call was cancelled", thrown.message)
        assertEquals(1, calls.size, "the request left")
    }

    /** Opening the client takes time: a ticket that lapsed meanwhile builds no writer at all. */
    @Test
    fun aTicketThatLapsesWhileTheClientOpensBuildsNoWriter() = runTest {
        val connection = FakeConnection(talos)
        connection.opening = { authority.window.close(lab.id) }
        assertEquals(WriteResult.NotSent(NotSentReason.LAPSED), send(ticket(), connection))
        assertEquals(1, connection.reads)
        assertEquals(0, talos.writersBuilt)
        assertTrue(calls.isEmpty())
    }

    private suspend fun sendShutdown(): WriteResult {
        open()
        return send(authority.ticket(lab.id, MachineWrite("10.0.0.21", MachineAction.Shutdown)))
    }

    /**
     * Another CA, on the confirmed endpoints, is another server: what the attempt's connection trusts is compared with
     * the confirmed cluster's stored CA, so a session built with another CA sends nothing.
     */
    @Test
    fun anotherCaIsAnotherServer() = runTest {
        talos.trust = ConnectionTrust(TrustKind.CUSTOM_CA, listOf(digest(OTHER_CA)))
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(ticket()))
        talos.trust = ConnectionTrust(TrustKind.CUSTOM_CA, listOf(digest(FIXTURE_CA).uppercase()))
        assertIs<WriteResult.Accepted>(send(ticket()), "the same digest in capitals is the same CA")
        assertEquals(1, calls.size)
    }

    /**
     * Every certificate of the CA PEM is a trust anchor, so the whole list is bound, in order: one certificate more, one
     * fewer, or the same two in another order is another server; the confirmed bundle of two is sent.
     */
    @Test
    fun anAddedCertificateIsAnotherServer() = runTest {
        talos.trust = ConnectionTrust(TrustKind.CUSTOM_CA, listOf(digest(FIXTURE_CA), digest(OTHER_CA)))
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(ticket()), "one added to the confirmed one")
        val bundle = registered(pem(CA_ONE, CA_TWO))
        talos.trust = ConnectionTrust(TrustKind.CUSTOM_CA, listOf(digest(CA_ONE)))
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(ticketOf(bundle), cluster = bundle.id), "the first alone")
        talos.trust = ConnectionTrust(TrustKind.CUSTOM_CA, listOf(digest(CA_TWO), digest(CA_ONE)))
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(ticketOf(bundle), cluster = bundle.id), "another order")
        assertTrue(calls.isEmpty())
        talos.trust = ConnectionTrust(TrustKind.CUSTOM_CA, listOf(digest(CA_ONE), digest(CA_TWO)))
        assertEquals(WriteResult.Accepted("actor-1"), send(ticketOf(bundle), cluster = bundle.id))
    }

    /** A connection whose trust talos-kmp cannot name (a transport a consumer built) never matches a confirmed CA. */
    @Test
    fun anUnknownTrustIsAnotherServer() = runTest {
        talos.trust = ConnectionTrust(TrustKind.UNKNOWN)
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(ticket()))
        // A stored CA that holds no certificate admits no trust at all.
        val empty = registered("no certificate here")
        talos.trust = ConnectionTrust(TrustKind.UNKNOWN)
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(ticketOf(empty), cluster = empty.id))
        assertTrue(calls.isEmpty())
    }

    /** A registration of [lab]'s endpoints under another id with [caPem], stored where the window reads it. */
    private suspend fun registered(caPem: String): io.github.johnnycube.poctos.domain.model.TalosCluster {
        val cluster = Fixtures.cluster(
            id = "bundle-${clusters.observeAll().first().size}",
            endpoints = lab.endpoints,
            roles = Fixtures.roles(TalosRole.ADMIN),
        )
            .copy(caPem = caPem)
        clusters.save(cluster)
        return cluster
    }

    private suspend fun ticketOf(cluster: io.github.johnnycube.poctos.domain.model.TalosCluster): WriteTicket {
        val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(cluster.id)) as Outcome.Success).value
        assertIs<OpenWriteWindow.Result.Opened>(authority.openWriteWindow(cluster.id, proof))
        return authority.ticket(cluster.id, reboot)
    }

    private companion object {
        /** The DER bytes of the fixtures' CA PEM, whose body is `TEST`. */
        val FIXTURE_CA: ByteArray = Base64.getDecoder().decode("TEST")
        val OTHER_CA: ByteArray = "another CA".encodeToByteArray()
        val CA_ONE: ByteArray = "the first CA of a bundle".encodeToByteArray()
        val CA_TWO: ByteArray = "the second CA of a bundle".encodeToByteArray()

        /** The SHA-256 of [der], lowercase hex: what talos-kmp reports per certificate. */
        fun digest(der: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

        /** A PEM of one `CERTIFICATE` block per DER, in order, with 64 characters per line. */
        fun pem(vararg ders: ByteArray): String = ders.joinToString("") { der ->
            "-----BEGIN CERTIFICATE-----\n" + Base64.getEncoder().encodeToString(der).chunked(64).joinToString("\n") +
                "\n-----END CERTIFICATE-----\n"
        }

        /** A path talos-kmp's guard refuses: a write method without the writer's gate. */
        const val REFUSED_PATH = "/machine.MachineService/Reboot"
    }
}
