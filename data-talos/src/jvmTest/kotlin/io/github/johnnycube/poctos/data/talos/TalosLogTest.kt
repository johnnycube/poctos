package io.github.johnnycube.poctos.data.talos

import dev.talos.api.common.ContainerDriver
import dev.talos.api.common.Data
import dev.talos.api.machine.DmesgRequest
import dev.talos.api.machine.LogsRequest
import io.github.johnnycube.poctos.data.talos.writes.TalosWriteChannels
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.RecordedRequest
import okio.ByteString.Companion.encodeUtf8
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** Followed logs through the gateway against a fake apid that keeps the stream open. */
class TalosLogTest {
    private val pki = TestPki()
    private val apid = FakeApid(pki)
    private val factory =
        TalosSessionFactory(Dispatchers.IO, TalosWriteChannels.forTests(TestWriteAuthority().window), callTimeout = 5.seconds)

    @AfterTest
    fun stop() = apid.close()

    private suspend fun session(
        endpoints: List<String> = listOf(apid.endpoint),
        caPem: String = TestPki.pem(pki.ca),
    ): ManagedClusterSession {
        val (keys, certificate) = pki.client("os:reader")
        val identity = VaultSecret.TalosIdentity(TestPki.pem(certificate), SecretValue(TestPki.goEd25519KeyPem(keys)))
        val cluster = Fixtures.cluster(endpoints = endpoints).copy(caPem = caPem)
        return (factory.create(cluster) { Outcome.Success(identity) } as Outcome.Success).value
    }

    private fun data(text: String) = Data(common_bytes = text.encodeUtf8())

    private fun body(request: RecordedRequest): ByteArray = request.body!!.toByteArray().drop(5).toByteArray()

    /** Collects [events] in the background: what arrived is in the channel, the collection itself in the result. */
    private fun CoroutineScope.collect(events: Flow<LogEvent>): Pair<Channel<LogEvent>, Deferred<Unit>> {
        val received = Channel<LogEvent>(Channel.UNLIMITED)
        val end = async(Dispatchers.Default) {
            try {
                events.collect { received.send(it) }
            } finally {
                received.close()
            }
        }
        return received to end
    }

    private suspend fun Channel<LogEvent>.next(): LogEvent = withTimeout(5.seconds) { receive() }

    @Test
    fun aServiceLogIsFollowedFromItsTailOnTheNamedNode() = runBlocking<Unit> {
        val streams = apid.stream("/machine.MachineService/Logs")
        session().use { session ->
            val (events, end) = collect(session.log("10.20.0.21", LogSource.Service("kubelet"), tailLines = 500))
            val stream = streams.next()
            stream.send(data("first line\nsecond li"), data("ne\n"))
            assertEquals(LogEvent.Line(LogLine("first line")), events.next())
            assertEquals(LogEvent.Line(LogLine("second line")), events.next())
            assertFalse(end.isCompleted, "a followed log stays open")

            end.cancelAndJoin()
            assertTrue(stream.awaitClientGone(), "cancelling the collector ends the call on the wire")
        }
        val request = apid.requests.single()
        assertEquals("10.20.0.21", request.headers["node"])
        assertEquals(
            LogsRequest(namespace = "system", id = "kubelet", driver = ContainerDriver.CONTAINERD, follow = true, tail_lines = 500),
            LogsRequest.ADAPTER.decode(body(request)),
        )
    }

    @Test
    fun theKernelLogStartsWithItsBufferOrWithNewMessagesOnly() = runBlocking<Unit> {
        val streams = apid.stream("/machine.MachineService/Dmesg")
        session().use { session ->
            for (tail in listOf(500, 0)) {
                val (events, end) = collect(session.log("10.20.0.21", LogSource.Kernel, tailLines = tail))
                val stream = streams.next()
                stream.send(data("kern:    info: [2026-12-08T09:13:43.118021000Z]: virtio_net virtio1 eth0: renamed\n SUBSYSTEM=net\n"))
                assertEquals(
                    "kern:    info: [2026-12-08T09:13:43.118021000Z]: virtio_net virtio1 eth0: renamed",
                    (events.next() as LogEvent.Line).line.text,
                )
                assertEquals(" SUBSYSTEM=net", (events.next() as LogEvent.Line).line.text)
                end.cancelAndJoin()
            }
        }
        assertEquals(
            listOf(DmesgRequest(follow = true, tail = false), DmesgRequest(follow = true, tail = true)),
            apid.requests.map { DmesgRequest.ADAPTER.decode(body(it)) },
        )
    }

    @Test
    fun aLogThatTheNodeEndsEndsWithEndedAfterItsLines() = runBlocking<Unit> {
        val streams = apid.stream("/machine.MachineService/Logs")
        session().use { session ->
            val all = async(Dispatchers.Default) { session.log(null, LogSource.Service("etcd"), 10).toList() }
            val stream = streams.next()
            stream.send(data("one\n"))
            stream.end()
            assertEquals(listOf(LogEvent.Line(LogLine("one")), LogEvent.Ended), withTimeout(5.seconds) { all.await() })
        }
    }

    @Test
    fun aStreamThatBreaksFailsAsUnreachableAfterItsLines() = runBlocking<Unit> {
        val streams = apid.stream("/machine.MachineService/Logs")
        session().use { session ->
            val all = async(Dispatchers.Default) { session.log(null, LogSource.Service("etcd"), 10).toList() }
            val stream = streams.next()
            stream.send(data("one\n"))
            stream.breakOff()
            val events = withTimeout(5.seconds) { all.await() }
            assertEquals(LogEvent.Line(LogLine("one")), events.first())
            assertIs<TalosFailure.Unreachable>(assertIs<LogEvent.Failed>(events.last()).failure)
        }
    }

    @Test
    fun aRefusedLogAndAnUnknownOneFailTyped() = runBlocking<Unit> {
        apid.on("/machine.MachineService/Dmesg") { FakeApid.status(7, "not authorized") }
        apid.on("/machine.MachineService/Logs") { FakeApid.status(2, "log \"nosuch\" was not registered") }
        session().use { session ->
            assertEquals(
                listOf(LogEvent.Failed(TalosFailure.PermissionDenied("not authorized"))),
                session.log(null, LogSource.Kernel, 0).toList(),
            )
            assertEquals(
                listOf(LogEvent.Failed(TalosFailure.Server("UNKNOWN", "log \"nosuch\" was not registered"))),
                session.log(null, LogSource.Service("nosuch"), 10).toList(),
            )
        }
    }

    @Test
    fun aServerOutsideThePinnedCaFailsBeforeAnyRequest() = runBlocking<Unit> {
        apid.stream("/machine.MachineService/Logs")
        val events = session(caPem = TestPki.pem(TestPki().ca)).use { it.log(null, LogSource.Service("kubelet"), 10).toList() }
        assertIs<TalosFailure.Unreachable>(assertIs<LogEvent.Failed>(events.single()).failure)
        assertEquals(0, apid.requests.size)
    }

    /** Something other than apid answers there, a proxy that ends TLS or a firewall that inspects it: refused, typed. */
    @Test
    fun anEndpointThatSpeaksOnlyTls12FailsForItsTlsVersion() = runBlocking<Unit> {
        FakeApid(pki, protocols = listOf("TLSv1.2")).use { old ->
            old.stream("/machine.MachineService/Logs")
            val events = session(endpoints = listOf(old.endpoint)).use { it.log(null, LogSource.Service("kubelet"), 10).toList() }
            val failure = assertIs<TalosFailure.TlsVersionUnsupported>(assertIs<LogEvent.Failed>(events.single()).failure)
            assertTrue(failure.everyEndpoint)
            assertEquals(0, old.requests.size)
        }
    }

    @Test
    fun anEndpointOutOfReachFailsAsUnreachable() = runBlocking<Unit> {
        val port = ServerSocket(0).use { it.localPort }
        val events = session(endpoints = listOf("127.0.0.1:$port")).use { it.log(null, LogSource.Kernel, 0).toList() }
        assertIs<TalosFailure.Unreachable>(assertIs<LogEvent.Failed>(events.single()).failure)
    }

    @Test
    fun anInvalidNodeIsRefusedBeforeAnyCallWithoutNamingIt() = runBlocking<Unit> {
        val events = session().use { it.log("not a node", LogSource.Service("kubelet"), 10).toList() }
        assertEquals(listOf(LogEvent.Failed(TalosFailure.UnaskableNode)), events)
        assertEquals(0, apid.requests.size)
    }

    @Test
    fun anOverlongLineIsCutAndMarked() = runBlocking<Unit> {
        val streams = apid.stream("/machine.MachineService/Logs")
        session().use { session ->
            val (events, end) = collect(session.log(null, LogSource.Service("kubelet"), 10))
            val stream = streams.next()
            val long = "x".repeat(20 * 1024)
            stream.send(*long.chunked(1024).map(::data).toTypedArray(), data("\nshort\n"))
            val first = (events.next() as LogEvent.Line).line
            assertEquals(16 * 1024, first.text.length)
            assertTrue(first.truncated)
            assertEquals(LogEvent.Line(LogLine("short")), events.next())
            end.cancelAndJoin()
        }
    }

    /** Why a lock cancels the screens' work first: a closed session fails a stream that still runs. */
    @Test
    fun closingTheSessionEndsAFollowedLogAsUnreachable() = runBlocking<Unit> {
        val streams = apid.stream("/machine.MachineService/Logs")
        val session = session()
        val (events, end) = collect(session.log(null, LogSource.Service("kubelet"), 10))
        streams.next().send(data("one\n"))
        assertEquals(LogEvent.Line(LogLine("one")), events.next())
        session.close()
        assertIs<TalosFailure.Unreachable>(assertIs<LogEvent.Failed>(events.next()).failure)
        withTimeout(5.seconds) { end.await() }
    }

    private inline fun <T> ManagedClusterSession.use(block: (ManagedClusterSession) -> T): T = try {
        block(this)
    } finally {
        close()
    }
}
