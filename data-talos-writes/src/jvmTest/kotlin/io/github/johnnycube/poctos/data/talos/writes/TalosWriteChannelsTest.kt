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
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.taloskmp.client.RebootMode
import io.github.johnnycube.taloskmp.client.TalosClient
import io.github.johnnycube.taloskmp.client.NotSentReason as LibraryNotSent
import io.github.johnnycube.taloskmp.client.TalosEndpoint
import io.github.johnnycube.taloskmp.client.TalosException
import io.github.johnnycube.taloskmp.client.TalosWriterProvider
import io.github.johnnycube.taloskmp.client.WriteAccepted
import io.github.johnnycube.taloskmp.writes.OutgoingWrite
import io.github.johnnycube.taloskmp.writes.SendCheck
import io.github.johnnycube.taloskmp.writes.TalosWriter
import io.github.johnnycube.taloskmp.writes.WriteAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import java.lang.reflect.Proxy
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The write channel's checks (M4-5 steps A2 and A3), on a client whose writer asks the channel's check before every
 * endpoint attempt, as talos-kmp's does, and records what it let through: a ticket of the graph's window for the confirmed
 * cluster is sent once; a ticket of a second window and a ticket for another cluster id send nothing and never reach the
 * client; an attempt to an endpoint the user did not confirm (`SERVER_CHANGED`), an attempt that is not the confirmed
 * write, and a ticket that lapsed between two endpoint attempts send nothing.
 */
class TalosWriteChannelsTest {
    private val time = TestTime()
    private val reauth = FakeReauth()
    private val lab = Fixtures.cluster(id = "lab", endpoints = listOf("10.0.0.10", "cp-2.lab:50000"), roles = Fixtures.roles(TalosRole.ADMIN))
    private val urls =
        Fixtures.cluster(id = "urls", endpoints = listOf("https://cp-1.lab/", "cp-2.lab:50000/"), roles = Fixtures.roles(TalosRole.ADMIN))
    private val clusters = FakeClusterRepository(listOf(lab, urls))
    private val authority = TestWriteAuthority(time, verifier = reauth, clusters = clusters)
    private val channels = TalosWriteChannels.forTests(authority.window)
    private val reboot = MachineWrite("10.0.0.21", MachineAction.Reboot)
    private val calls = mutableListOf<String>()

    /** What the next attempts throw after the check said yes, or null for an accepted write. */
    private var failing: Throwable? = null

    /** Runs after an attempt left, before it fails or is accepted: a lock that closes the session under the call. */
    private var afterSending: () -> Unit = {}

    /** How many writers the channel built. */
    private var writers = 0

    /** The endpoints the client dials, in order, as talos-kmp names them; those in [unreachable] fail and the next is tried. */
    private var dials = listOf("10.0.0.10:50000", "cp-2.lab:50000")
    private val unreachable = mutableSetOf<String>()

    /** Called after a failed attempt, before the next is asked: the library's own wait between endpoints. */
    private var betweenAttempts: () -> Unit = {}

    /** Changes what an attempt says before the check is asked: a client that would send another write than asked. */
    private var tamper: (OutgoingWrite) -> OutgoingWrite = { it }

    private val reads = Proxy.newProxyInstance(TalosClient::class.java.classLoader, arrayOf(TalosClient::class.java)) { _, method, _ ->
        error("the channel only writes: ${method.name}")
    } as TalosClient

    /** A client that writes as talos-kmp's does: the check before each endpoint attempt, the next endpoint only after one not reached. */
    private val talos: TalosClient = object : TalosClient by reads, TalosWriterProvider {
        override fun writer(check: SendCheck): TalosWriter = object : TalosWriter {
            init {
                writers++
            }

            override suspend fun reboot(node: String, mode: RebootMode): WriteAccepted =
                write(check, OutgoingWrite(WriteAction.REBOOT, node, "-", mode, false, null, false, 1), "reboot($node)")

            override suspend fun shutdown(node: String, force: Boolean): WriteAccepted =
                write(check, OutgoingWrite(WriteAction.SHUTDOWN, node, "-", null, force, null, false, 1), "shutdown($node)")

            override suspend fun upgrade(
                node: String,
                image: String,
                stage: Boolean,
                force: Boolean,
                rebootMode: RebootMode,
                timeout: Duration,
            ): WriteAccepted = write(check, OutgoingWrite(WriteAction.UPGRADE, node, "-", rebootMode, force, image, stage, 1), "upgrade($node)")
        }

        private fun write(check: SendCheck, asked: OutgoingWrite, call: String): WriteAccepted {
            dials.forEachIndexed { index, endpoint ->
                val attempt = tamper(
                    OutgoingWrite(asked.action, asked.node, endpoint, asked.rebootMode, asked.force, asked.image, asked.stage, index + 1),
                )
                if (!check.allows(attempt)) throw TalosException.NotSent(LibraryNotSent.REFUSED, attempt.attempt)
                if (endpoint in unreachable) {
                    betweenAttempts()
                    return@forEachIndexed
                }
                calls += "$call at $endpoint"
                afterSending()
                failing?.let { throw it }
                return WriteAccepted("actor-1", "")
            }
            throw TalosException.Unavailable("no endpoint")
        }
    }

    private inner class FakeConnection : WriteConnection {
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

    private suspend fun send(ticket: WriteTicket, connection: WriteConnection = FakeConnection(), cluster: ClusterId = lab.id) =
        channels.forCluster(cluster, connection).send(ticket)

    @Test
    fun aTicketOfTheGraphsWindowToTheConfirmedClusterIsSent() = runTest {
        assertEquals(WriteResult.Accepted("actor-1", ""), send(ticket()))
        assertEquals(listOf("reboot(10.0.0.21) at 10.0.0.10:50000"), calls)
        // The next endpoint, when the first cannot be reached, is the same cluster.
        unreachable += "10.0.0.10:50000"
        assertIs<WriteResult.Accepted>(send(ticket()))
        assertEquals("reboot(10.0.0.21) at cp-2.lab:50000", calls.last())
    }

    @Test
    fun aTicketOfASecondWindowSendsNothing() = runTest {
        val secondReauth = FakeReauth()
        val second = TestWriteAuthority(time, verifier = secondReauth, clusters = clusters)
        val secondProof = (secondReauth.authenticate(ReauthPurpose.OpenWriteWindow(lab.id)) as Outcome.Success).value
        assertIs<OpenWriteWindow.Result.Opened>(second.openWriteWindow(lab.id, secondProof))
        open()
        val foreign = second.ticket(lab.id, reboot)
        val connection = FakeConnection()
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(foreign, connection))
        assertEquals(0, connection.reads, "refused before the client is read")
        assertTrue(calls.isEmpty())
        assertTrue(channels.sendsOnlyTicketsOf(authority.window) && !channels.sendsOnlyTicketsOf(second.window))
    }

    /**
     * The design's breach H2 in poctos: the gateway pairs the ticket's cluster id with a client of another cluster. The
     * library names the endpoint of each attempt, so the client's own endpoint is what is compared, not a report.
     */
    @Test
    fun aClientOfAnotherClusterSendsNothing() = runTest {
        dials = listOf("10.0.0.99:50000")
        val moved = ticket()
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(moved))
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(moved), "and the ticket is spent")
        // A client that tries a confirmed endpoint first and another one next: the second attempt is refused.
        dials = listOf("10.0.0.10:50000", "10.0.0.99:50000")
        unreachable += "10.0.0.10:50000"
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(ticket()))
        assertTrue(calls.isEmpty())
    }

    /**
     * A cluster whose stored endpoints read as a talosconfig may write them, `https://host/` and `host:port/` (A2 review
     * M1), as the import and the gateway accept them: the ticket's server reads them the same, so the write goes out to
     * the endpoints talos-kmp names for them.
     */
    @Test
    fun aClusterWithEndpointsWrittenAsUrlsSends() = runTest {
        suspend fun urlTicket(): WriteTicket {
            val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(urls.id)) as Outcome.Success).value
            assertIs<OpenWriteWindow.Result.Opened>(authority.openWriteWindow(urls.id, proof))
            return authority.ticket(urls.id, reboot)
        }
        dials = urls.endpoints.map { TalosEndpoint.parse(it).toString() }
        assertEquals(WriteResult.Accepted("actor-1", ""), send(urlTicket(), cluster = urls.id))
        dials = listOf("cp-3.lab:50000")
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(urlTicket(), cluster = urls.id))
        assertEquals(listOf("reboot(10.0.0.21) at cp-1.lab:50000"), calls)
    }

    /**
     * The domain reads a stored endpoint as talos-kmp does, and the library names an attempt's endpoint by its
     * `TalosEndpoint`: the two readings must agree, or a confirmed cluster could not be written to (A2 notes, "for A3").
     * The domain keeps its own copy because it has no library; this holds the copy to the library's parser.
     */
    @Test
    fun theTicketsReadingOfAnEndpointIsTheLibrarys() = runTest {
        val forms = listOf(
            "10.0.0.10", "10.0.0.10:50001", "CP-1.Lab", "cp-1.lab:50000", "https://cp-1.lab/", "cp-1.lab:50000//", "fd00::1",
            "[FD00::1]", "[fd00::1]:6443", "https://[fd00::1]/", "[fd00::1]50001", " cp-1.lab ",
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

    /** What leaves must be the confirmed write: another node, an upgrade, a power cycle or force is refused at the check. */
    @Test
    fun anAttemptThatIsNotTheConfirmedWriteSendsNothing() = runTest {
        val changes = listOf<(OutgoingWrite) -> OutgoingWrite>(
            { OutgoingWrite(it.action, "10.0.0.22", it.endpoint, it.rebootMode, it.force, it.image, it.stage, it.attempt) },
            { OutgoingWrite(WriteAction.SHUTDOWN, it.node, it.endpoint, null, false, null, false, it.attempt) },
            { OutgoingWrite(WriteAction.UPGRADE, it.node, it.endpoint, RebootMode.DEFAULT, false, "ghcr.io/x/installer:v1", false, it.attempt) },
            { OutgoingWrite(it.action, it.node, it.endpoint, RebootMode.POWERCYCLE, false, null, false, it.attempt) },
        )
        changes.forEach { change ->
            tamper = change
            assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket()))
        }
        tamper = { OutgoingWrite(it.action, it.node, it.endpoint, null, true, null, false, it.attempt) }
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), sendShutdown())
        assertTrue(calls.isEmpty())
    }

    /** The check is asked before every endpoint attempt: a window that closes while the first endpoint fails stops the next. */
    @Test
    fun aTicketThatLapsesBetweenTwoEndpointsSendsNothing() = runTest {
        unreachable += "10.0.0.10:50000"
        betweenAttempts = { authority.window.close(lab.id) }
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket()))
        betweenAttempts = { authority.window.closeAll() }
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket()))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun aTicketForAnotherClusterIdGoesNowhere() = runTest {
        val connection = FakeConnection()
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket(), connection, ClusterId("edge")))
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
        failing = TalosException.Unavailable("down")
        assertEquals(WriteResult.Refused(TalosFailure.Unreachable("mapped: down")), send(ticket()))
        failing = TalosException.UnknownOutcome(null, "lost")
        assertEquals(WriteResult.Unknown("NO_ANSWER"), send(ticket()))
    }

    /**
     * The run-time fence of talos-kmp refusing a request, while the session is open, is a fault of the library, with
     * nothing sent: no retry, and the action log says LIBRARY_REFUSED.
     */
    @Test
    fun theLibrarysOwnRefusalIsAFaultOfTheLibrary() = runTest {
        failing = IllegalStateException(TRANSPORT_REFUSED)
        val result = send(ticket())
        assertEquals(WriteResult.Refused(LIBRARY_REFUSED, LIBRARY_REFUSED_DETAIL), result)
        assertTrue((LIBRARY_REFUSED as TalosFailure.Unexpected).message.contains("fault of the library"), "$result")
        assertEquals(1, calls.size, "asked once, not again")
    }

    /**
     * The same exception from a session that closed while the call was out (a lock, an eviction, a removal) does not
     * prove that nothing left: an unknown outcome (A3 review M2). talos-kmp 0.3.0 itself ends a write whose client closed
     * under it as `UnknownOutcome` or `Unavailable`; the fake throws the library's one `IllegalStateException` with the
     * session closed at that moment, the case kube-kmp has in pock8s.
     */
    @Test
    fun theLibrarysFaultFromAClosedSessionIsAnUnknownOutcome() = runTest {
        val connection = FakeConnection()
        failing = IllegalStateException(TRANSPORT_REFUSED)
        afterSending = { connection.closed.value = true }
        assertEquals(WriteResult.Unknown("SESSION_CLOSED"), send(ticket(), connection))
        assertEquals(1, calls.size)
    }

    /**
     * A cancellation that comes out of the call after the request left is rethrown as it is, never taken for "nothing was
     * sent": on the JVM it is an `IllegalStateException`, whose catch would have said so (A3 review M1). The domain's send
     * then tells it from its own cancellation (`SENDER_CANCELLED`).
     */
    @Test
    fun aCancellationAfterTheRequestLeftIsRethrown() = runTest {
        failing = CancellationException("the call was cancelled")
        val ticket = ticket()
        val thrown = assertFailsWith<CancellationException> { send(ticket) }
        assertEquals("the call was cancelled", thrown.message)
        assertEquals(1, calls.size, "the request left")
    }

    /** Opening the client takes time: a ticket that lapsed meanwhile builds no writer at all. */
    @Test
    fun aTicketThatLapsesWhileTheClientOpensBuildsNoWriter() = runTest {
        val connection = FakeConnection()
        connection.opening = { authority.window.close(lab.id) }
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(ticket(), connection))
        assertEquals(1, connection.reads)
        assertEquals(0, writers)
        assertTrue(calls.isEmpty())
    }

    private suspend fun sendShutdown(): WriteResult {
        open()
        return send(authority.ticket(lab.id, MachineWrite("10.0.0.21", MachineAction.Shutdown)))
    }

    private companion object {
        /** talos-kmp's message when its transport refuses a request (`notAllowed`). */
        const val TRANSPORT_REFUSED =
            "the transport refused /machine.MachineService/Reboot, which this call may not send; nothing was sent. This is a fault of talos-kmp"
    }
}
