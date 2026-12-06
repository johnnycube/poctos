package io.github.johnnycube.poctos.data.talos

import cosi.resource.GetResponse
import cosi.resource.ListResponse
import cosi.resource.Resource
import cosi.resource.Spec
import dev.talos.api.common.Metadata
import dev.talos.api.common.NetIP
import dev.talos.api.machine.Version
import dev.talos.api.machine.VersionInfo
import dev.talos.api.machine.VersionResponse
import dev.talos.api.resource.definitions.cluster.MemberSpec
import dev.talos.api.resource.definitions.enums.RuntimeMachineStage
import dev.talos.api.resource.definitions.runtime.MachineStatusSpec
import dev.talos.api.resource.definitions.runtime.MachineStatusStatus
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.toByteString
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds
import cosi.resource.Metadata as CosiMetadata
import dev.talos.api.resource.definitions.enums.MachineType as ProtoMachineType

/** The gateway against a fake apid with an Ed25519 CA and required client certificates. */
class TalosSessionTest {
    private val pki = TestPki()
    private val apid = FakeApid(pki)
    private val factory = TalosSessionFactory(Dispatchers.IO, callTimeout = 5.seconds)

    @AfterTest
    fun stop() = apid.close()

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

    @Test
    fun aVaultFailureStopsTheSessionBeforeAnyConnection() = runBlocking<Unit> {
        val result = factory.create(Fixtures.cluster(endpoints = listOf(apid.endpoint))) { Outcome.Failure(TalosFailure.VaultLocked) }
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), result)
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

    private inline fun <T> ManagedClusterSession.use(block: (ManagedClusterSession) -> T): T = try {
        block(this)
    } finally {
        close()
    }
}
