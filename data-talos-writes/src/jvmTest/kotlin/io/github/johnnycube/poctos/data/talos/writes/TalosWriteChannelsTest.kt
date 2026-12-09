package io.github.johnnycube.poctos.data.talos.writes

import io.github.johnnycube.poctos.domain.model.CaFingerprint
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
import io.github.johnnycube.taloskmp.client.TalosException
import io.github.johnnycube.taloskmp.client.WriteAccepted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The write channel's checks before a call (M4-5 step A2), on a client that records what reaches it: a ticket of the
 * graph's window for the confirmed cluster is sent once; a ticket of a second window, a client the gateway reports for
 * another cluster (`SERVER_CHANGED`) and a ticket for another cluster id send nothing and never reach the client.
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

    /** A client whose writes record their call and answer as the node would, or throw [failing]; it reads nothing. */
    private var failing: TalosException? = null
    private val reads = Proxy.newProxyInstance(TalosClient::class.java.classLoader, arrayOf(TalosClient::class.java)) { _, method, _ ->
        error("the channel only writes: ${method.name}")
    } as TalosClient
    private val talos: TalosClient = object : TalosClient by reads {
        override suspend fun reboot(node: String, mode: RebootMode): WriteAccepted = write("reboot($node)")

        override suspend fun shutdown(node: String, force: Boolean): WriteAccepted = write("shutdown($node)")

        private fun write(call: String): WriteAccepted {
            calls += call
            failing?.let { throw it }
            return WriteAccepted("actor-1", "")
        }
    }

    private inner class FakeConnection(endpoints: List<String> = lab.endpoints, ca: CaFingerprint = lab.caFingerprint) : WriteConnection {
        private val connected = ConnectedClient(talos, endpoints, ca)
        var reads = 0
        override val client: ConnectedClient get() = connected.also { reads++ }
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
        channels.forCluster(cluster, connection, Dispatchers.Unconfined).send(ticket)

    @Test
    fun aTicketOfTheGraphsWindowToTheConfirmedClusterIsSent() = runTest {
        assertEquals(WriteResult.Accepted("actor-1", ""), send(ticket()))
        assertEquals(listOf("reboot(10.0.0.21)"), calls)
        // The same cluster written otherwise, and a client of fewer of its endpoints, is the same cluster.
        assertIs<WriteResult.Accepted>(send(ticket(), FakeConnection(listOf("10.0.0.10:50000"), CaFingerprint(lab.caFingerprint.sha256Hex.uppercase()))))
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

    @Test
    fun aClientOfAnotherClusterSendsNothing() = runTest {
        val moved = ticket()
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(moved, FakeConnection(endpoints = listOf("10.0.0.99"))))
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), send(moved), "and the ticket is spent")
        val mixed = ticket()
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(mixed, FakeConnection(endpoints = lab.endpoints + "10.0.0.99")))
        val otherCa = ticket()
        assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), send(otherCa, FakeConnection(ca = CaFingerprint("00".repeat(32)))))
        assertTrue(calls.isEmpty())
    }

    /**
     * A cluster whose stored endpoints read as a talosconfig may write them, `https://host/` and `host:port/` (A2 review
     * M1), as the import and the gateway accept them: the ticket's server reads them the same, so the write goes out to
     * a client the gateway reports with those endpoints, written either way.
     */
    @Test
    fun aClusterWithEndpointsWrittenAsUrlsSends() = runTest {
        suspend fun urlTicket(): WriteTicket {
            val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(urls.id)) as Outcome.Success).value
            assertIs<OpenWriteWindow.Result.Opened>(authority.openWriteWindow(urls.id, proof))
            return authority.ticket(urls.id, reboot)
        }
        assertEquals(WriteResult.Accepted("actor-1", ""), send(urlTicket(), FakeConnection(urls.endpoints), urls.id))
        assertIs<WriteResult.Accepted>(send(urlTicket(), FakeConnection(listOf("cp-1.lab:50000", "CP-2.lab")), urls.id))
        assertEquals(
            WriteResult.NotSent(NotSentReason.SERVER_CHANGED),
            send(urlTicket(), FakeConnection(listOf("https://cp-3.lab/")), urls.id),
        )
        assertEquals(listOf("reboot(10.0.0.21)", "reboot(10.0.0.21)"), calls)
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
}
