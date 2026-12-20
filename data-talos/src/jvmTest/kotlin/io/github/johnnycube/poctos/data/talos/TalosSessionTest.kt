package io.github.johnnycube.poctos.data.talos

import cosi.resource.GetResponse
import cosi.resource.ListResponse
import cosi.resource.Resource
import cosi.resource.Spec
import dev.talos.api.common.Metadata
import dev.talos.api.common.NetIP
import dev.talos.api.machine.ServiceInfo
import dev.talos.api.machine.ServiceList
import dev.talos.api.machine.ServiceListResponse
import dev.talos.api.machine.Version
import dev.talos.api.machine.VersionInfo
import dev.talos.api.machine.VersionResponse
import dev.talos.api.resource.definitions.cluster.MemberSpec
import dev.talos.api.resource.definitions.enums.RuntimeMachineStage
import dev.talos.api.resource.definitions.runtime.MachineStatusSpec
import dev.talos.api.resource.definitions.runtime.MachineStatusStatus
import io.github.johnnycube.poctos.data.talos.writes.TalosWriteChannels
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.NodeName
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.taloskmp.client.TalosClients
import io.github.johnnycube.taloskmp.client.TalosEndpoint
import io.github.johnnycube.taloskmp.client.TalosException
import io.github.johnnycube.taloskmp.client.TalosIdentity
import io.github.johnnycube.taloskmp.testing.FakeTalosClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.ByteString.Companion.toByteString
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import cosi.resource.Metadata as CosiMetadata
import dev.talos.api.machine.ServiceHealth as ProtoServiceHealth
import dev.talos.api.resource.definitions.enums.MachineType as ProtoMachineType

/** The gateway against a fake apid with an Ed25519 CA and required client certificates. */
class TalosSessionTest {
    private val pki = TestPki()
    private val apid = FakeApid(pki)
    private val factory =
        TalosSessionFactory(Dispatchers.IO, TalosWriteChannels.forTests(TestWriteAuthority().window), callTimeout = 5.seconds)

    /** Holds the answer of a call that the test lets the server keep open. */
    private val answer = CountDownLatch(1)

    @AfterTest
    fun stop() {
        answer.countDown()
        apid.close()
    }

    /** A Version call that the server receives and does not answer until the test ends. */
    private fun holdVersion(): CountDownLatch {
        val received = CountDownLatch(1)
        apid.on("/machine.MachineService/Version") {
            received.countDown()
            answer.await(30, TimeUnit.SECONDS)
            FakeApid.ok(VersionResponse(listOf(Version(version = VersionInfo(tag = "v1")))))
        }
        return received
    }

    private fun identity(vararg roles: String = arrayOf("os:reader")): VaultSecret.TalosIdentity {
        val (keys, certificate) = pki.client(*roles)
        return VaultSecret.TalosIdentity(TestPki.pem(certificate), SecretValue(TestPki.goEd25519KeyPem(keys)))
    }

    private suspend fun session(
        endpoints: List<String> = listOf(apid.endpoint),
        caPem: String = TestPki.pem(pki.ca),
        identity: VaultSecret.TalosIdentity = identity(),
    ): ManagedClusterSession {
        val cluster = Fixtures.cluster(endpoints = endpoints).copy(caPem = caPem)
        return (factory.create(cluster) { Outcome.Success(identity) } as Outcome.Success).value
    }

    @Test
    fun versionIsAskedOfTheNamedNode() = runBlocking<Unit> {
        apid.answer(
            "/machine.MachineService/Version",
            VersionResponse(
                listOf(Version(metadata = Metadata(hostname = "cp-1"), version = VersionInfo(tag = "v1.14.7", arch = "amd64"))),
            ),
        )
        val version = session().use { it.version("10.20.0.11") }
        assertEquals("v1.14.7", (version as Outcome.Success).value.tag)
        assertEquals("10.20.0.11", apid.requests.single().headers["node"])
    }

    @Test
    fun membersAndMachineStatusMapIntoTheDomain() = runBlocking<Unit> {
        apid.answer(
            "/cosi.resource.State/List",
            ListResponse(
                Resource(
                    CosiMetadata(id = "cp-1"),
                    Spec(
                        proto_spec = MemberSpec(
                            node_id = "cp-1",
                            hostname = "talos-cp-1",
                            machine_type = ProtoMachineType.TYPE_CONTROL_PLANE,
                            addresses = listOf(NetIP(byteArrayOf(10, 20, 0, 11).toByteString())),
                            operating_system = "Talos (v1.14.7)",
                        ).encodeByteString(),
                    ),
                ),
            ),
        )
        apid.answer(
            "/cosi.resource.State/Get",
            GetResponse(
                Resource(
                    CosiMetadata(id = "machine-status"),
                    Spec(
                        proto_spec = MachineStatusSpec(
                            stage = RuntimeMachineStage.MACHINE_STAGE_RUNNING,
                            status = MachineStatusStatus(ready = true),
                        ).encodeByteString(),
                    ),
                ),
            ),
        )
        session().use { session ->
            val member = (session.members(null) as Outcome.Success).value.single()
            assertEquals("talos-cp-1", member.hostname)
            assertEquals(MachineType.CONTROL_PLANE, member.machineType)
            assertEquals("10.20.0.11", member.node)
            val status = (session.machineStatus("10.20.0.11") as Outcome.Success).value
            assertEquals(MachineStage.RUNNING, status.stage)
            assertEquals(true, status.ready)
        }
    }

    /** The mapping is written out, with UNKNOWN for what talos-kmp may add: none of today's stages may fall into that. */
    @Test
    fun everyStageHasItsNameInTheDomain() = runBlocking<Unit> {
        session().use { session ->
            for (stage in RuntimeMachineStage.entries) {
                val spec = MachineStatusSpec(stage = stage, status = MachineStatusStatus(ready = true)).encodeByteString()
                apid.answer("/cosi.resource.State/Get", GetResponse(Resource(CosiMetadata(id = "machine"), Spec(proto_spec = spec))))
                val status = (session.machineStatus("10.20.0.11") as Outcome.Success).value
                assertEquals(stage.name, "MACHINE_STAGE_${status.stage}")
            }
        }
    }

    /** Each health is shown as what it is: an unhealthy service read as unknown would look like no finding at all. */
    @Test
    fun theHealthOfAServiceMapsIntoTheDomain() = runBlocking<Unit> {
        val services = listOf(
            ServiceInfo(id = "etcd", state = "Running", health = ProtoServiceHealth(healthy = true)),
            ServiceInfo(id = "kubelet", state = "Running", health = ProtoServiceHealth(healthy = false, last_message = "probe failed")),
            ServiceInfo(id = "machined", state = "Running", health = ProtoServiceHealth(unknown = true)),
        )
        apid.answer("/machine.MachineService/ServiceList", ServiceListResponse(listOf(ServiceList(services = services))))
        val shown = session().use { it.services("10.20.0.11") }.let { (it as Outcome.Success).value }
        assertEquals(
            mapOf("etcd" to ServiceHealth.HEALTHY, "kubelet" to ServiceHealth.UNHEALTHY, "machined" to ServiceHealth.UNKNOWN),
            shown.associate { it.id to it.health },
        )
        assertEquals("probe failed", shown.single { it.id == "kubelet" }.healthMessage)
    }

    /** The factory's call timeout is the client's: the library's own default is 15 seconds. */
    @Test
    fun theCallTimeoutReachesTheLibrary() = runBlocking<Unit> {
        holdVersion()
        val short = TalosSessionFactory(Dispatchers.IO, TalosWriteChannels.forTests(TestWriteAuthority().window), callTimeout = 1.seconds)
        val cluster = Fixtures.cluster(endpoints = listOf(apid.endpoint)).copy(caPem = TestPki.pem(pki.ca))
        val session = (short.create(cluster) { Outcome.Success(identity()) } as Outcome.Success).value
        session.use {
            val start = TimeSource.Monotonic.markNow()
            assertEquals(Outcome.Failure(TalosFailure.Timeout), it.version(null))
            assertTrue(start.elapsedNow() < 6.seconds, "ended after ${start.elapsedNow()}")
        }
    }

    /** 5 seconds to connect, whatever the library's default is; a call timeout not above that leaves it to the library. */
    @Test
    fun theConnectTimeoutOfAPhoneIsFiveSeconds() {
        fun settings(call: Duration): Pair<Duration, Duration> {
            var seen: Pair<Duration, Duration>? = null
            TalosClients.create(listOf(TalosEndpoint.parse(apid.endpoint)), TestPki.pem(pki.ca), identity = null) {
                timeouts(call)
                seen = callTimeout to connectTimeout
            }.close()
            return checkNotNull(seen)
        }
        assertEquals(10.seconds to 5.seconds, settings(call = 10.seconds))
        assertEquals(5.seconds, settings(call = 5.seconds).first)
        assertTrue(settings(call = 5.seconds).second < 5.seconds)
    }

    @Test
    fun aRefusedCallIsPermissionDeniedWithTheServersWords() = runBlocking<Unit> {
        apid.on("/machine.MachineService/ServiceList") { FakeApid.status(7, "not authorized") }
        val result = session().use { it.services("10.20.0.11") }
        assertEquals(Outcome.Failure(TalosFailure.PermissionDenied("not authorized")), result)
    }

    @Test
    fun aServerOutsideThePinnedCaIsUnreachableNotTrusted() = runBlocking<Unit> {
        apid.answer("/machine.MachineService/Version", VersionResponse(listOf(Version(version = VersionInfo(tag = "v1")))))
        val result = session(caPem = TestPki.pem(TestPki().ca)).use { it.version(null) }
        assertIs<TalosFailure.Unreachable>((result as Outcome.Failure).failure)
        assertEquals(0, apid.requests.size)
    }

    @Test
    fun aClosedPortIsUnreachable() = runBlocking<Unit> {
        val port = ServerSocket(0).use { it.localPort }
        val result = session(endpoints = listOf("127.0.0.1:$port")).use { it.version(null) }
        assertIs<TalosFailure.Unreachable>((result as Outcome.Failure).failure)
    }

    /** A server that is not apid, such as a proxy that ends TLS: not a network problem, so not [TalosFailure.Unreachable]. */
    @Test
    fun aServerThatSpeaksOnlyTls12IsItsOwnFailure() = runBlocking<Unit> {
        FakeApid(pki, protocols = listOf("TLSv1.2")).use { old ->
            old.answer("/machine.MachineService/Version", VersionResponse(listOf(Version(version = VersionInfo(tag = "v1")))))
            val result = session(endpoints = listOf(old.endpoint)).use { it.version(null) }
            val detail = "${old.endpoint} does not speak TLS 1.3, the only version this client accepts"
            assertEquals(Outcome.Failure(TalosFailure.TlsVersionUnsupported(everyEndpoint = true, detail)), result)
            assertEquals(0, old.requests.size)
        }
    }

    /**
     * It says more than an endpoint out of reach, in either order; but that endpoint may come back, a node that reboots
     * behind a load balancer that ends TLS, so the failure says that not every endpoint refused for the TLS version.
     */
    @Test
    fun theTlsVersionWinsOverAnEndpointOutOfReach() = runBlocking<Unit> {
        FakeApid(pki, protocols = listOf("TLSv1.2")).use { old ->
            val closed = "127.0.0.1:${ServerSocket(0).use { it.localPort }}"
            for (endpoints in listOf(listOf(old.endpoint, closed), listOf(closed, old.endpoint))) {
                val result = session(endpoints = endpoints).use { it.version(null) }
                val failure = assertIs<TalosFailure.TlsVersionUnsupported>((result as Outcome.Failure).failure, "$endpoints")
                assertFalse(failure.everyEndpoint, "$endpoints")
            }
        }
    }

    @Test
    fun twoEndpointsThatSpeakOnlyTls12AreEveryEndpoint() = runBlocking<Unit> {
        FakeApid(pki, protocols = listOf("TLSv1.2")).use { first ->
            FakeApid(pki, protocols = listOf("TLSv1.2")).use { second ->
                val result = session(endpoints = listOf(first.endpoint, second.endpoint)).use { it.version(null) }
                assertTrue(assertIs<TalosFailure.TlsVersionUnsupported>((result as Outcome.Failure).failure).everyEndpoint)
            }
        }
    }

    @Test
    fun aCallMovesOnFromATls12EndpointToApid() = runBlocking<Unit> {
        FakeApid(pki, protocols = listOf("TLSv1.2")).use { old ->
            apid.answer("/machine.MachineService/Version", VersionResponse(listOf(Version(version = VersionInfo(tag = "v1")))))
            val result = session(endpoints = listOf(old.endpoint, apid.endpoint)).use { it.version(null) }
            assertEquals("v1", (result as Outcome.Success).value.tag)
        }
    }

    /**
     * An endpoint the certificate does not name, such as a load balancer whose name `machine.certSANs` lacks, is
     * its own failure with the names the certificate has; nothing is sent, and asking again repeats it.
     */
    @Test
    fun aCertificateThatDoesNotNameTheEndpointSaysSo() = runBlocking<Unit> {
        FakeApid(pki, presented = pki.server(ip = "10.20.0.11")).use { balancer ->
            balancer.answer("/machine.MachineService/Version", VersionResponse(listOf(Version(version = VersionInfo(tag = "v1")))))
            val result = session(endpoints = listOf(balancer.endpoint)).use { it.version(null) }
            val expected = TalosFailure.ServerNameMismatch("127.0.0.1", listOf("10.20.0.11"), everyEndpoint = true)
            assertEquals(Outcome.Failure(expected), result)
            assertTrue(expected.repeatsUntilFixed)
            assertEquals(0, balancer.requests.size)
        }
    }

    /** Beside an endpoint out of reach, which may come back, not every endpoint lacked its name; in either order. */
    @Test
    fun aNameMismatchBesideAnEndpointOutOfReachIsNotEveryEndpoint() = runBlocking<Unit> {
        FakeApid(pki, presented = pki.server(ip = "10.20.0.11")).use { balancer ->
            val closed = "127.0.0.1:${ServerSocket(0).use { it.localPort }}"
            for (endpoints in listOf(listOf(balancer.endpoint, closed), listOf(closed, balancer.endpoint))) {
                val result = session(endpoints = endpoints).use { it.version(null) }
                val failure = assertIs<TalosFailure.ServerNameMismatch>((result as Outcome.Failure).failure, "$endpoints")
                assertFalse(failure.everyEndpoint, "$endpoints")
                assertFalse(failure.repeatsUntilFixed, "$endpoints")
            }
        }
    }

    @Test
    fun aCallMovesOnFromAnEndpointWithoutItsNameToApid() = runBlocking<Unit> {
        FakeApid(pki, presented = pki.server(ip = "10.20.0.11")).use { balancer ->
            apid.answer("/machine.MachineService/Version", VersionResponse(listOf(Version(version = VersionInfo(tag = "v1")))))
            val result = session(endpoints = listOf(balancer.endpoint, apid.endpoint)).use { it.version(null) }
            assertEquals("v1", (result as Outcome.Success).value.tag)
        }
    }

    /** The names come from the server's certificate: at most 16 reach the screen, each cut at a DNS name's 253 characters. */
    @Test
    fun theCertificatesNamesAreBounded() {
        val names = (1..20).map { "n$it.lab" } + "x".repeat(400)
        val mismatch = TalosException.ServerNameMismatch(TalosEndpoint("lb.lab", 443), names.reversed(), "does not name lb.lab")
        val failure = assertIs<TalosFailure.ServerNameMismatch>(TalosFailures.of(mismatch))
        assertEquals("lb.lab", failure.host)
        assertEquals(16, failure.certificateNames.size)
        assertEquals("x".repeat(253) + "…", failure.certificateNames.first())
        assertTrue(failure.everyEndpoint)
    }

    @Test
    fun aVaultFailureStopsTheSessionBeforeAnyConnection() = runBlocking<Unit> {
        val result = factory.create(Fixtures.cluster(endpoints = listOf(apid.endpoint))) { Outcome.Failure(TalosFailure.VaultLocked) }
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), result)
    }

    /** Stored before the import refused it: the client gets the usable endpoints in their order, whichever way round they stand. */
    @Test
    fun aClusterConnectsThroughItsUsableEndpointsAlone() = runBlocking<Unit> {
        var dialled = emptyList<TalosEndpoint>()
        val recording = TalosSessionFactory(Dispatchers.IO, 5.seconds, channels = null) { endpoints, _, _, _ ->
            dialled = endpoints
            FakeTalosClient()
        }
        val stored = Fixtures.cluster(endpoints = listOf("10.0.0.256", "cp-2.lab", "::::", "10.1", "cp-1.lab"))
        assertIs<Outcome.Success<*>>(recording.create(stored) { Outcome.Success(identity()) })
        assertEquals(listOf("cp-2.lab:50000", "cp-1.lab:50000"), dialled.map { it.toString() })

        apid.answer("/machine.MachineService/Version", VersionResponse(listOf(Version(version = VersionInfo(tag = "v1")))))
        for (endpoints in listOf(listOf("10.0.0.256", apid.endpoint), listOf(apid.endpoint, "10.0.0.256"))) {
            session(endpoints).use { assertIs<Outcome.Success<*>>(it.version(null), "$endpoints") }
        }
    }

    /** With none to dial the first is named, and the key is not read. */
    @Test
    fun aClusterWithoutAUsableEndpointNamesTheFirst() = runBlocking<Unit> {
        val stored = Fixtures.cluster(endpoints = listOf("1:2:3:4:5:6:7::1", "cp..lab", "010.0.0.1"))
        val result = factory.create(stored) { error("the key was read") }
        assertEquals(Outcome.Failure(TalosFailure.InvalidEndpoint("1:2:3:4:5:6:7::1")), result)
    }

    /** Names OkHttp cannot dial, the second one known to the library alone: the failure names them and not the identity. */
    @Test
    fun aPunycodeNameThatCannotBeDialledIsNamedOrLeftOut() = runBlocking<Unit> {
        for (name in listOf("xn--c.lab", "xn--e-xbb.lab")) {
            val alone = factory.create(Fixtures.cluster(endpoints = listOf(name))) { error("the key was read") }
            assertEquals(Outcome.Failure(TalosFailure.InvalidEndpoint(name)), alone)
            val beside = Fixtures.cluster(endpoints = listOf(name, apid.endpoint)).copy(caPem = TestPki.pem(pki.ca))
            val (key, certificate) = pki.client()
            val identity = VaultSecret.TalosIdentity(TestPki.pem(certificate), SecretValue(TestPki.pem(key)))
            val opened = factory.create(beside) { Outcome.Success(identity) }
            assertTrue(opened is Outcome.Success, "$name: $opened")
            opened.value.close()
        }
    }

    @Test
    fun anUnusableStoredIdentityFailsWithoutDescribingIt() = runBlocking<Unit> {
        val broken = VaultSecret.TalosIdentity(
            TestPki.pem(pki.client().second),
            SecretValue("-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----\n"),
        )
        val result = factory.create(Fixtures.cluster(endpoints = listOf(apid.endpoint)).copy(caPem = TestPki.pem(pki.ca))) {
            Outcome.Success(broken)
        }
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("the stored identity or CA cannot be used")), result)
    }

    /**
     * A lock cancels the caller of a call the server holds open: the call ends at once, not at its timeout, and gives
     * no answer at all, not even a failure. Wire cancels the HTTP call with its coroutine, which resets the stream.
     */
    @Test
    fun aCancelledCallEndsAtOnceWithoutAnAnswer() = runBlocking<Unit> {
        val received = holdVersion()
        session().use { session ->
            var outcome: Outcome<*>? = null
            val call = launch(Dispatchers.Default) { outcome = session.version(null) }
            assertTrue(received.await(10, TimeUnit.SECONDS))
            val start = TimeSource.Monotonic.markNow()
            withTimeout(2.seconds) {
                call.cancel()
                call.join()
            }
            assertTrue(call.isCancelled)
            assertEquals(null, outcome)
            assertTrue(start.elapsedNow() < 1.seconds, "ended after ${start.elapsedNow()}")
        }
    }

    /**
     * Closing a session ends a call that still runs within moments, with the failure of a closed client (talos-kmp
     * closes a client's connections since 1172c9e). That failure is why a lock cancels the calls first: it must not
     * reach a screen.
     */
    @Test
    fun closingTheSessionEndsACallInFlightAtOnceAsUnreachable() = runBlocking<Unit> {
        val received = holdVersion()
        val session = session()
        val call = async(Dispatchers.Default) { session.version(null) }
        assertTrue(received.await(10, TimeUnit.SECONDS))
        val start = TimeSource.Monotonic.markNow()
        session.close()
        val result = withTimeout(4.seconds) { call.await() }
        assertIs<TalosFailure.Unreachable>((result as Outcome.Failure).failure)
        assertTrue(start.elapsedNow() < 3.seconds, "ended after ${start.elapsedNow()}, the call timeout is 5 s")
    }

    /** A lock that cancels an open while its client is built: the client holds the key, so it is closed, not dropped. */
    @Test
    fun aClientBuiltForACancelledOpenIsClosed() = runBlocking<Unit> {
        val building = CountDownLatch(1)
        val built = CompletableDeferred<FakeTalosClient>()
        val release = CountDownLatch(1)
        val factory =
            TalosSessionFactory(Dispatchers.IO, 5.seconds, TalosWriteChannels.forTests(TestWriteAuthority().window)) { _, _, _, _ ->
                building.countDown()
                release.await(10, TimeUnit.SECONDS)
                FakeTalosClient().also { built.complete(it) }
            }
        val cluster = Fixtures.cluster(endpoints = listOf(apid.endpoint)).copy(caPem = TestPki.pem(pki.ca))
        val open = launch(Dispatchers.Default) { factory.create(cluster) { Outcome.Success(identity()) } }
        assertTrue(building.await(10, TimeUnit.SECONDS))
        open.cancel()
        release.countDown()
        open.join()
        val client = withTimeout(5.seconds) { built.await() }
        assertTrue(client.isClosed)
    }

    /** The library throws on such a name, before any call; it came from a node or a talosconfig, and must not end the app. */
    @Test
    fun aNodeThatCannotBeNamedFailsEveryCallOnItsOwnAndAsksNobody() = runBlocking<Unit> {
        session().use { session ->
            for (node in listOf("", "knöten", "a,b", "10.0.0.2,10.0.0.3", "a b")) {
                val answers = listOf(
                    session.members(
                        node,
                    ),
                    session.version(node), session.identity(node), session.machineStatus(node), session.services(node),
                    session.memory(
                        node,
                    ),
                    session.loadAverage(node), session.etcdMembers(node), session.etcdStatus(node), session.disks(node),
                    session.networkLinks(node), session.networkAddresses(node), session.mounts(node), session.kubernetesEndpoint(node),
                    session.apiServerPort(node, "cp-1"),
                )
                answers.forEach { assertEquals(Outcome.Failure(TalosFailure.UnaskableNode), it, node) }
                for (source in listOf(LogSource.Kernel, LogSource.Service("kubelet"))) {
                    assertEquals(listOf(LogEvent.Failed(TalosFailure.UnaskableNode)), session.log(node, source, 10).toList(), node)
                }
            }
        }
        assertEquals(0, apid.requests.size)
    }

    /**
     * The domain keeps a copy of the library's rule ([NodeName]), because it has no library: what it lets through never throws there,
     * and what it refuses the library would not have sent.
     */
    @Test
    fun theDomainAsksByEveryNameTheLibraryTakesAndByNoOther() = runBlocking<Unit> {
        val pem = identity()
        val nobody = TalosEndpoint.parse("127.0.0.1:${ServerSocket(0).use { it.localPort }}")
        val client = TalosClients.create(
            listOf(nobody),
            TestPki.pem(pki.ca),
            TalosIdentity.Pem(pem.certificatePem, pem.privateKeyPem.reveal()),
        )
        val names = listOf("", "a b", "a,b", "knöten", "fd00::1", "fe80::1%eth0", "talos-cp-1.lan") + (0..0x100).map { "a${it.toChar()}" }
        client.use {
            for (name in names) {
                if (NodeName.isAskable(name)) {
                    assertFailsWith<TalosException>(name) { client.version(name) }
                } else {
                    assertFailsWith<IllegalArgumentException>(name) { client.version(name) }
                }
            }
        }
    }

    private inline fun <T> ManagedClusterSession.use(block: (ManagedClusterSession) -> T): T = try {
        block(this)
    } finally {
        close()
    }
}
