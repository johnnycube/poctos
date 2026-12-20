package io.github.johnnycube.poctos.data.talos

import cosi.resource.Resource
import cosi.resource.Spec
import io.github.johnnycube.poctos.data.talos.writes.TalosWriteChannels
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.NodeIdentity
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import cosi.resource.Metadata as CosiMetadata

/** What a node says it is, which a write checks against what the user confirmed: its own name and machine type. */
class TalosIdentityTest {
    private val pki = TestPki()
    private val apid = FakeApid(pki)
    private val node = "10.20.0.21"

    @AfterTest
    fun stop() = apid.close()

    private suspend fun session(): ManagedClusterSession {
        val (keys, certificate) = pki.client("os:operator")
        val identity = VaultSecret.TalosIdentity(TestPki.pem(certificate), SecretValue(TestPki.goEd25519KeyPem(keys)))
        val cluster = Fixtures.cluster(endpoints = listOf(apid.endpoint)).copy(caPem = TestPki.pem(pki.ca))
        val created = TalosSessionFactory(
            Dispatchers.IO,
            TalosWriteChannels.forTests(TestWriteAuthority().window),
            callTimeout = 5.seconds,
        ).create(cluster) {
            Outcome.Success(identity)
        }
        return (created as Outcome.Success).value
    }

    private fun machineType(yaml: String) = Resource(
        CosiMetadata(namespace = "config", type = "MachineTypes.config.talos.dev", id = "machine-type", version = "1", phase = "running"),
        Spec(yaml_spec = yaml),
    )

    private fun hostnameStatus(yaml: String) = Resource(
        CosiMetadata(namespace = "network", type = "HostnameStatuses.net.talos.dev", id = "hostname", version = "1", phase = "running"),
        Spec(yaml_spec = yaml),
    )

    private suspend fun identityOf(status: String, type: String = "controlplane\n"): Outcome<NodeIdentity> {
        apid.cosi(listOf(hostnameStatus(status), machineType(type)))
        val session = session()
        return try {
            session.identity(node)
        } finally {
            session.close()
        }
    }

    @Test
    fun theNodeNamesItselfAndItsType() = runBlocking<Unit> {
        assertEquals(
            Outcome.Success(NodeIdentity("talos-cp-1", MachineType.CONTROL_PLANE)),
            identityOf("hostname: talos-cp-1\ndomainname: \"\"\n"),
        )
        assertEquals(setOf(node), apid.requests.map { it.headers["node"] }.toSet(), "every question went to the node itself")
    }

    /**
     * Discovery publishes the hostname with its domain (Talos's `FQDN()`), so that is the name the node
     * answers with too. The Hostname call would give the short kernel name and refuse every node with a DHCP domain.
     */
    @Test
    fun aNodeWithADomainAnswersWithItsFullName() = runBlocking<Unit> {
        assertEquals(
            Outcome.Success(NodeIdentity("talos-worker-1.fritz.box", MachineType.WORKER)),
            identityOf("hostname: talos-worker-1\ndomainname: fritz.box\n", "worker\n"),
        )
    }

    @Test
    fun theYamlIsReadAsGoWritesItAndNothingElse() {
        assertEquals("talos-cp-1", nameOf("hostname: talos-cp-1\n"))
        assertEquals("talos-cp-1.lan", nameOf("domainname: lan\nhostname: talos-cp-1\n"))
        assertEquals("123.lan", nameOf("hostname: \"123\"\ndomainname: 'lan'\n"))
        assertEquals("", nameOf("hostname: \"\"\ndomainname: lan\n"), "no name stays no name, whatever the domain")
        assertNull(nameOf("domainname: lan\n"), "no hostname field")
        assertNull(nameOf("hostname:\n  nested: x\n"), "a nested value")
        assertNull(nameOf("hostname: \"a\\u0041\"\n"), "an escape")
        assertNull(nameOf("hostname: |\n  talos\n"), "a block scalar")
        assertNull(nameOf("hostname: talos # comment\n"), "a comment")
    }

    @Test
    fun anUnreadableStatusIsAFailureNotAGuess() = runBlocking<Unit> {
        assertEquals(Outcome.Failure(TalosFailure.Protocol("unreadable HostnameStatus")), identityOf("hostname: [a, b]\n"))
    }

    @Test
    fun aTypeItDoesNotKnowIsUnknownAndARefusalIsAFailure() = runBlocking<Unit> {
        assertEquals(MachineType.WORKER, machineTypeOf("worker"))
        assertEquals(MachineType.INIT, machineTypeOf("init"))
        assertEquals(MachineType.UNKNOWN, machineTypeOf("toaster"))
        val resources = listOf(hostnameStatus("hostname: talos-cp-1\n"), machineType("worker\n"))
        apid.cosi(resources, refused = setOf("HostnameStatuses.net.talos.dev"))
        val session = session()
        try {
            assertIs<TalosFailure.PermissionDenied>((session.identity(node) as Outcome.Failure).failure)
        } finally {
            session.close()
        }
    }
}
