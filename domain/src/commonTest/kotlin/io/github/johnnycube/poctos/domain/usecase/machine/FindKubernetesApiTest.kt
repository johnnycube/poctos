package io.github.johnnycube.poctos.domain.usecase.machine

import io.github.johnnycube.poctos.domain.model.KubernetesApi
import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.ReportedServer
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeMachine
import io.github.johnnycube.poctos.domain.testing.TalosCall
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Where the cluster's Kubernetes API is: the endpoint a control plane node names, else one API server, else unknown. */
class FindKubernetesApiTest {
    private val cluster = DemoTalos.homelab.id
    private val sessions = FakeClusterSessions(DemoTalos::script)
    private val session = sessions.session(cluster)
    private val cp1 = "10.20.0.11"
    private val cp2 = "10.20.0.12"
    private val apiServer = KubernetesApi.ApiServer(KubernetesServer.of(cp1, 6443)!!)

    private suspend fun find(): KubernetesApi = FindKubernetesApi(sessions)(cluster, session.machines.values.map { it.member })

    private fun machine(node: String, change: FakeMachine.() -> FakeMachine) {
        session.machines[node] = session.machines.getValue(node).change()
    }

    private fun asked(call: TalosCall) = session.calls.filter { it.first == call }.map { it.second }

    @Test
    fun theFirstControlPlaneNodeNamesTheEndpoint() = runTest {
        assertEquals(KubernetesApi.ClusterEndpoint(KubernetesServer.of("k8s.homelab.invalid", 6443)!!), find())
        assertEquals(listOf<String?>(cp1), asked(TalosCall.KUBERNETES_ENDPOINT), "one call, to a control plane node")
        assertEquals(emptyList(), asked(TalosCall.API_SERVER_PORT))
    }

    @Test
    fun withoutAnEndpointTheFirstControlPlanesApiServerStandsForItAndSaysSo() = runTest {
        machine(cp1) { copy(kubernetesEndpoint = null, apiServerPort = 7443) }
        assertEquals(KubernetesApi.ApiServer(KubernetesServer.of(cp1, 7443)!!), find(), "discovery's port, not a constant")
    }

    @Test
    fun aRefusedOrUnknownListFallsBack() = runTest {
        listOf(
            TalosFailure.NotFound("doesn't exist"),
            TalosFailure.PermissionDenied("not authorized"),
            TalosFailure.UnknownResourceType("KubePrismEndpoints.kubernetes.talos.dev"),
        ).forEach { failure ->
            session.failures[TalosCall.KUBERNETES_ENDPOINT] = failure
            assertEquals(apiServer, find(), "$failure")
        }
    }

    /** Only a list that is missing or may not be read stands for "no endpoint"; any other failure is no answer at all. */
    @Test
    fun aFailureThatIsNoAnswerIsUnknownAndNoApiServer() = runTest {
        listOf(
            TalosFailure.Unauthenticated,
            TalosFailure.ServerNameMismatch("10.20.0.11", listOf("talos-cp-1"), everyEndpoint = true),
            TalosFailure.TlsVersionUnsupported(everyEndpoint = true),
            TalosFailure.Protocol("bad frame"),
            TalosFailure.Server("Internal", "boom"),
            TalosFailure.Unexpected("odd"),
            TalosFailure.VaultLocked,
        ).forEach { failure ->
            session.failures[TalosCall.KUBERNETES_ENDPOINT] = failure
            assertEquals(KubernetesApi.Unknown, find(), "$failure")
        }
        assertEquals(emptyList(), asked(TalosCall.API_SERVER_PORT), "no API server is made up")
    }

    /** The API server shown is the node that answered, never one that was out of reach. */
    @Test
    fun theFallbackNamesTheControlPlaneThatAnswered() = runTest {
        machine(cp1) { copy(failures = mapOf(TalosCall.KUBERNETES_ENDPOINT to TalosFailure.Unreachable("rebooting"))) }
        machine(cp2) { copy(kubernetesEndpoint = null, apiServerPort = 7443) }
        assertEquals(KubernetesApi.ApiServer(KubernetesServer.of(cp2, 7443)!!), find())
        assertEquals(listOf<String?>(cp2), asked(TalosCall.API_SERVER_PORT))
    }

    /** Entry 0 that no other device can use is not skipped for entry 1: the node's word on the endpoint is gone. */
    @Test
    fun aLoopbackEmptyOrHostileEndpointFallsBack() = runTest {
        listOf(
            ReportedServer("localhost", 6443),
            ReportedServer("127.0.0.1", 6443),
            ReportedServer("::1", 6443),
            ReportedServer("", 6443),
            ReportedServer("k8s.example/@evil.example", 6443),
            ReportedServer("k8s.example", 0),
        ).forEach { reported ->
            machine(cp1) { copy(kubernetesEndpoint = reported) }
            assertEquals(apiServer, find(), "$reported")
        }
    }

    @Test
    fun aControlPlaneNodeOutOfReachIsPassedOver() = runTest {
        machine(cp1) { copy(failures = mapOf(TalosCall.KUBERNETES_ENDPOINT to TalosFailure.Unreachable("rebooting"))) }
        assertEquals("k8s.homelab.invalid", find().server?.host)
        assertEquals(listOf<String?>(cp1, cp2), asked(TalosCall.KUBERNETES_ENDPOINT))
    }

    /** A connection error is no missing list: no API server is made up, and the rows say what is out of reach. */
    @Test
    fun withNoNodeInReachTheAddressIsUnknown() = runTest {
        listOf(TalosFailure.Unreachable("refused"), TalosFailure.Timeout).forEach { failure ->
            session.failures[TalosCall.KUBERNETES_ENDPOINT] = failure
            assertEquals(KubernetesApi.Unknown, find())
            assertNull(find().server)
        }
        assertEquals(emptyList(), asked(TalosCall.API_SERVER_PORT))
    }

    @Test
    fun aFallbackThatFailsOrIsNoAddressIsUnknown() = runTest {
        machine(cp1) { copy(kubernetesEndpoint = null, apiServerPort = null) }
        assertEquals(KubernetesApi.Unknown, find())
        machine(cp1) { copy(apiServerPort = 70_000) }
        assertEquals(KubernetesApi.Unknown, find())
        machine(cp1) { copy(apiServerPort = 6443, member = member.copy(addresses = listOf("127.0.0.1", "10.20.0.11"))) }
        assertEquals(KubernetesApi.Unknown, find(), "the first address, never the next one")
        machine(cp1) { copy(apiServerPort = 6443, member = member.copy(addresses = emptyList())) }
        assertEquals(KubernetesApi.Unknown, find())
        session.failures[TalosCall.API_SERVER_PORT] = TalosFailure.PermissionDenied("not authorized")
        assertEquals(KubernetesApi.Unknown, find())
    }

    /** Only one worker is asked, and it has no API server to fall back to. */
    @Test
    fun withoutAControlPlaneTheFirstMachineIsAsked() = runTest {
        val workers = DemoTalos.homelabMachines().drop(3).map { it.member }
        machine(workers[0].node) { copy(kubernetesEndpoint = ReportedServer("k8s.homelab.invalid", 443)) }
        assertEquals("https://k8s.homelab.invalid", FindKubernetesApi(sessions)(cluster, workers).server?.url)
        machine(workers[0].node) { copy(kubernetesEndpoint = null) }
        assertEquals(KubernetesApi.Unknown, FindKubernetesApi(sessions)(cluster, workers))
        assertEquals(KubernetesApi.Unknown, FindKubernetesApi(sessions)(cluster, emptyList()))
        assertEquals(setOf<String?>(workers[0].node), asked(TalosCall.KUBERNETES_ENDPOINT).toSet())
    }

    @Test
    fun aLockedVaultIsUnknownAndACancelledCallerGetsNothing() = runTest {
        sessions.failures[cluster] = TalosFailure.VaultLocked
        assertEquals(KubernetesApi.Unknown, find())
        sessions.failures.clear()
        session.ignoresCancellation = true
        session.hold(TalosCall.KUBERNETES_ENDPOINT)
        var answer: KubernetesApi? = null
        val job = launch { answer = find() }
        runCurrent()
        job.cancel()
        session.release()
        job.join()
        assertNull(answer)
    }

    @Test
    fun aControlPlaneThatCannotBeAskedIsPassedOver() = runTest {
        machine(cp1) { copy(member = member.copy(hostname = "", addresses = listOf("a,b"))) }
        assertEquals(KubernetesApi.ClusterEndpoint(KubernetesServer.of("k8s.homelab.invalid", 6443)!!), find())
        assertEquals(listOf<String?>(cp2), asked(TalosCall.KUBERNETES_ENDPOINT))
    }
}
