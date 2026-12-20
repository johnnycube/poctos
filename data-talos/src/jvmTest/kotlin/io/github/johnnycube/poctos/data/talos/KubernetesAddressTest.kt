package io.github.johnnycube.poctos.data.talos

import cosi.resource.GetRequest
import cosi.resource.ListRequest
import cosi.resource.Resource
import cosi.resource.Spec
import io.github.johnnycube.poctos.data.talos.writes.TalosWriteChannels
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.ReportedServer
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

/** Where a node says the Kubernetes API is: `KubePrismEndpoints`, and a member's API server port from discovery. */
class KubernetesAddressTest {
    private val pki = TestPki()
    private val apid = FakeApid(pki)
    private val node = "10.64.4.2"

    @AfterTest
    fun stop() = apid.close()

    private suspend fun <T> ask(question: suspend (ManagedClusterSession) -> T): T {
        val (keys, certificate) = pki.client("os:reader")
        val identity = VaultSecret.TalosIdentity(TestPki.pem(certificate), SecretValue(TestPki.goEd25519KeyPem(keys)))
        val cluster = Fixtures.cluster(endpoints = listOf(apid.endpoint)).copy(caPem = TestPki.pem(pki.ca))
        val factory = TalosSessionFactory(Dispatchers.IO, TalosWriteChannels.forTests(TestWriteAuthority().window), callTimeout = 5.seconds)
        val session = (factory.create(cluster) { Outcome.Success(identity) } as Outcome.Success).value
        return try {
            question(session)
        } finally {
            session.close()
        }
    }

    private fun resource(namespace: String, type: String, id: String, yaml: String) = Resource(
        CosiMetadata(namespace = namespace, type = type, id = id, version = "9", phase = "running"),
        Spec(yaml_spec = yaml),
    )

    private fun endpoints(yaml: String, id: String = "k8s-cluster") =
        resource("k8s", "KubePrismEndpoints.kubernetes.talos.dev", id, yaml)

    private fun member(id: String, yaml: String) = resource("cluster", "Members.cluster.talos.dev", id, yaml)

    /** As Talos 1.14.7 answers for an endpoint that is a name: the endpoint, the node's own API server, the API servers. */
    private val listed = """
        |endpoints:
        |    - host: k8s.poctos-s4.test
        |      port: 16443
        |    - host: localhost
        |      port: 6443
        |    - host: 10.64.4.2
        |      port: 6443
        |
    """.trimMargin()

    private val controlPlane = """
        |nodeId: AbC
        |addresses:
        |    - 10.64.4.2
        |hostname: cp-1
        |machineType: controlplane
        |operatingSystem: Talos (v1.14.7)
        |controlPlane:
        |    port: 7443
        |
    """.trimMargin()

    @Test
    fun theFirstEntryIsTheEndpoint() = runBlocking<Unit> {
        apid.cosi(listOf(endpoints("endpoints:\n    - host: other\n      port: 1\n", id = "another"), endpoints(listed)))
        assertEquals(Outcome.Success(ReportedServer("k8s.poctos-s4.test", 16443)), ask { it.kubernetesEndpoint(node) })
        assertEquals(setOf(node), apid.requests.map { it.headers["node"] }.toSet())
    }

    /** Not skipped for a better one: the domain refuses it and says that it shows an API server instead. */
    @Test
    fun aLocalFirstEntryIsHandedOverAsItIs() = runBlocking<Unit> {
        apid.cosi(listOf(endpoints("endpoints:\n    - host: localhost\n      port: 6443\n    - host: 10.64.4.2\n      port: 6443\n")))
        assertEquals(Outcome.Success(ReportedServer("localhost", 6443)), ask { it.kubernetesEndpoint(node) })
    }

    @Test
    fun noResourceAndAnEmptyListAreNoEndpoint() = runBlocking<Unit> {
        apid.cosi(listOf(endpoints(listed, id = "another")))
        assertEquals(Outcome.Success(null), ask { it.kubernetesEndpoint(node) })
        apid.cosi(listOf(endpoints("endpoints: []\n")))
        assertEquals(Outcome.Success(null), ask { it.kubernetesEndpoint(node) })
    }

    @Test
    fun aRefusedListAndAnUnknownTypeAreTheirFailures() = runBlocking<Unit> {
        apid.cosi(listOf(endpoints(listed)), refused = setOf("KubePrismEndpoints.kubernetes.talos.dev"))
        assertIs<TalosFailure.PermissionDenied>((ask { it.kubernetesEndpoint(node) } as Outcome.Failure).failure)
        apid.cosi(listOf(member("cp-1", controlPlane)))
        assertIs<TalosFailure.UnknownResourceType>((ask { it.kubernetesEndpoint(node) } as Outcome.Failure).failure)
    }

    @Test
    fun discoveryNamesThePortOfAControlPlanesApiServer() = runBlocking<Unit> {
        apid.cosi(listOf(member("cp-1", controlPlane), member("worker-1", controlPlane.substringBefore("controlPlane:"))))
        assertEquals(Outcome.Success(7443L), ask { it.apiServerPort(node, "cp-1") })
        assertEquals(Outcome.Success(null), ask { it.apiServerPort(node, "worker-1") })
        assertEquals(Outcome.Success(null), ask { it.apiServerPort(node, "gone") })
        assertEquals(Outcome.Success(null), ask { it.apiServerPort(node, "") }, "a name discovery may send, and no crash")
    }

    /**
     * The address costs a read of these two kinds and nothing else; never the machine config, which `os:reader` may
     * not read. Also when the node has no `k8s-cluster` entry, and no member of that id, where a fallback would ask more.
     */
    @Test
    fun onlyTheEndpointsAndDiscoveryAreAsked() = runBlocking<Unit> {
        apid.cosi(listOf(endpoints(listed), member("cp-1", controlPlane)))
        ask { it.kubernetesEndpoint(node) }
        ask { it.apiServerPort(node, "cp-1") }
        assertOnlyTheEndpointsAndDiscoveryAsked()
    }

    @Test
    fun onlyTheEndpointsAndDiscoveryAreAskedWithoutTheClustersEntry() = runBlocking<Unit> {
        apid.cosi(listOf(endpoints(listed, id = "another"), member("cp-2", controlPlane)))
        assertEquals(Outcome.Success(null), ask { it.kubernetesEndpoint(node) })
        assertEquals(Outcome.Success(null), ask { it.apiServerPort(node, "cp-1") })
        assertOnlyTheEndpointsAndDiscoveryAsked()
    }

    private fun assertOnlyTheEndpointsAndDiscoveryAsked() {
        val asked = apid.requests.map { request ->
            val body = FakeApid.grpcBody(request)
            when (request.url.encodedPath) {
                "/cosi.resource.State/Get" -> GetRequest.ADAPTER.decode(body).type
                "/cosi.resource.State/List" -> ListRequest.ADAPTER.decode(body).type
                else -> request.url.encodedPath
            }
        }.toSet()
        assertEquals(
            setOf("KubePrismEndpoints.kubernetes.talos.dev", "Members.cluster.talos.dev"),
            asked - FakeApid.DEFINITION_TYPE,
        )
    }

    @Test
    fun theSpecIsReadWhateverItsIndentAndQuotes() {
        val expected = ReportedServer("fd00:64::2", 6443)
        assertEquals(expected, firstEndpointOf("endpoints:\n- host: fd00:64::2\n  port: 6443\n"))
        assertEquals(expected, firstEndpointOf("endpoints:\n  - host: \"fd00:64::2\"\n    port: 6443\n"))
        assertEquals(expected, firstEndpointOf("endpoints:\n    - port: 6443\n      host: 'fd00:64::2'\n"))
        assertEquals(ReportedServer("", 6443), firstEndpointOf("endpoints:\n    - host: \"\"\n      port: 6443\n"))
    }

    /** Only a plain host and a number; everything else is no endpoint, never a guess, and never entry 1. */
    @Test
    fun aSpecOfAnotherShapeIsNoEndpoint() {
        listOf(
            "",
            "endpoints:\n",
            "endpoints: null\n",
            "other:\n    - host: a\n      port: 1\n",
            "  endpoints:\n    - host: a\n      port: 1\n",
            "endpoints:\n    - host: a\n    - host: b\n      port: 1\n",
            "endpoints:\n    - port: 1\n    - host: b\n      port: 1\n",
            "endpoints:\n    - host: a\n      port: x\n",
            "endpoints:\n    - host: a\n      port: -1\n",
            "endpoints:\n    - host: a\n      port: 99999999999999999999\n",
            "endpoints:\n    - host: a\n      host: b\n      port: 1\n",
            "endpoints:\n    - host: a\n      port: 1\n      host: b\n",
            "endpoints:\n    - host: |-\n        a\n      port: 1\n",
            "endpoints:\n    - host: \"a\\u0000\"\n      port: 1\n",
            "endpoints:\n    - {host: a, port: 1}\n",
            "endpoints:\n    - host: ${"a".repeat(100_000)}\n      port: 1\n",
            "endpoints:\nother:\n    - host: a\n      port: 1\n",
            "endpoints:\n    nested:\n        - host: a\n          port: 1\n",
        ).forEach { assertNull(firstEndpointOf(it), it.take(80)) }
        listOf(
            "",
            "controlPlane:\n",
            "controlPlane: null\n",
            "controlPlane:\nport: 1\n",
            "controlPlane:\n    port: a\n",
            "port: 1\n",
        ).forEach {
            assertNull(apiServerPortOf(it), it)
        }
    }
}
