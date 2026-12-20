package io.github.johnnycube.poctos.domain.session

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSession
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessionFactory
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DefaultClusterSessionsTest {
    private val remote = Fixtures.cluster(id = "remote", endpoints = listOf("talos.example.com"))
    private val lan = Fixtures.cluster(id = "lan", endpoints = listOf("talos.example.com", "192.168.10.11:50000"))
    private val clusters = FakeClusterRepository(listOf(remote, lan))
    private val vault = FakeCredentialVault().apply {
        entries[remote.vaultRef] = Fixtures.identity()
        entries[lan.vaultRef] = Fixtures.identity()
    }
    private val access = FakeLocalNetworkAccess(LocalNetworkPermission.NOT_ASKED)
    private val factory = FakeClusterSessionFactory()
    private val sessions = DefaultClusterSessions(factory, clusters, vault, CheckLocalNetwork(access))

    @Test
    fun opensOnceAndReusesTheLiveSession() = runTest {
        val first = (sessions.open(remote.id) as Outcome.Success).value
        val second = (sessions.open(remote.id) as Outcome.Success).value
        assertSame(first, second)
        assertEquals(1, factory.created.size)
        assertEquals(1, factory.identitiesRead)
    }

    @Test
    fun anUnknownClusterFailsBeforeAnythingElse() = runTest {
        assertEquals(Outcome.Failure(TalosFailure.UnknownCluster(ClusterId("x"))), sessions.open(ClusterId("x")))
    }

    @Test
    fun aLockedVaultOpensNothingAndReadsNoCredential() = runTest {
        vault.lock()
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), sessions.open(remote.id))
        assertEquals(0, vault.reads)
        assertTrue(factory.created.isEmpty())
    }

    /** The failure of the one cluster reaches its screens as it is; the others open, and no row or entry goes. */
    @Test
    fun aClusterWithoutItsKeySaysSoAndTheOthersOpen() = runTest {
        access.permission = LocalNetworkPermission.GRANTED
        vault.entries -= remote.vaultRef
        assertEquals(Outcome.Failure(TalosFailure.ClientKeyUnreadable), sessions.open(remote.id))
        assertTrue(sessions.open(lan.id) is Outcome.Success)
        assertTrue(vault.deleted.isEmpty())
        assertEquals(remote, clusters.find(remote.id))
    }

    @Test
    fun anyEndpointOnTheLocalNetworkNeedsThePermissionFirst() = runTest {
        assertEquals(
            Outcome.Failure(TalosFailure.LocalNetworkDenied("192.168.10.11", LocalNetworkPermission.NOT_ASKED)),
            sessions.open(lan.id),
        )
        assertEquals(0, vault.reads)
        access.permission = LocalNetworkPermission.GRANTED
        assertTrue(sessions.open(lan.id) is Outcome.Success)
    }

    /**
     * A cluster from before the import refused such an endpoint goes on with its others. The wrong one is looked up by nobody, and
     * the local network is asked for the others alone: `10.1` would be 10.0.0.1 to the resolver.
     */
    @Test
    fun aClusterOpensThroughItsUsableEndpointsAlone() = runTest {
        for (endpoint in listOf("cp..lab", "::::", "10.1", "https://10.0.0.256")) {
            for (endpoints in listOf(listOf(endpoint, "talos.example.com"), listOf("talos.example.com", endpoint))) {
                val old = Fixtures.cluster(id = "old-$endpoints", endpoints = endpoints)
                clusters.save(old)
                vault.entries[old.vaultRef] = Fixtures.identity()
                access.lookups.clear()
                assertTrue(sessions.open(old.id) is Outcome.Success, "$endpoints")
                assertEquals(listOf("talos.example.com"), access.lookups)
            }
        }
    }

    /** With no usable endpoint it stays and says so, and nobody is asked: not the resolver, not the user, not the vault. */
    @Test
    fun aClusterWithoutAUsableEndpointSaysSoAndTheOthersOpen() = runTest {
        val old = Fixtures.cluster(id = "old", endpoints = listOf("cp..lab", "10.1", "::::"))
        clusters.save(old)
        assertEquals(Outcome.Failure(TalosFailure.InvalidEndpoint("cp..lab")), sessions.open(old.id))
        assertEquals(old, clusters.find(old.id))
        assertEquals(emptyList(), access.lookups)
        assertEquals(0, vault.reads)
        assertTrue(factory.created.isEmpty())
        assertTrue(sessions.open(remote.id) is Outcome.Success)
    }

    @Test
    fun betweenDisposeAllAndResumeNothingOpensEvenWithTheVaultOpen() = runTest {
        val session = (sessions.open(remote.id) as Outcome.Success).value
        sessions.disposeAll()
        assertTrue(factory.created.single().closed)
        assertTrue(sessions.live.value.isEmpty())
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), sessions.open(remote.id))
        val before = sessions.revision.value
        sessions.resume()
        assertEquals(before + 1, sessions.revision.value)
        val reopened = (sessions.open(remote.id) as Outcome.Success).value
        assertTrue(reopened !== session)
    }

    /** A new process starts locked, as the app lock does: no screen work runs before the first unlock resumes. */
    @Test
    fun aNewProcessRunsNoWorkUntilTheFirstUnlock() = runTest {
        var runs = 0
        sessions.whileUnlocked { runs++ }
        assertEquals(0, runs)
        sessions.resume()
        sessions.whileUnlocked { runs++ }
        assertEquals(1, runs)
    }

    @Test
    fun aLockCancelsTheCallsInFlightBeforeItClosesTheirSession() = runTest {
        sessions.resume()
        var answer: Outcome<*>? = null
        val load = launch {
            sessions.whileUnlocked {
                val session = (sessions.open(remote.id) as Outcome.Success).value
                (session as FakeClusterSession).hold()
                answer = session.version(null)
            }
        }
        runCurrent()
        val session = factory.created.single()
        assertEquals(1, session.inFlight)

        sessions.disposeAll()
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.VERSION to null), session.cancelled)
        assertEquals(0, session.inFlightAtClose, "the call ended before its session closed")
        assertTrue(session.closed)
        runCurrent()
        assertTrue(load.isCompleted)
        assertNull(answer, "nothing reached the caller, not even the failure of the closed session")
    }

    @Test
    fun whileLockedNoWorkStartsAndTheUnlockLetsItRunAgain() = runTest {
        sessions.disposeAll()
        var ran = false
        sessions.whileUnlocked { ran = true }
        assertFalse(ran)
        sessions.resume()
        sessions.whileUnlocked { ran = true }
        assertTrue(ran)
    }

    @Test
    fun aLockDoesNotWaitForAnOpenThatHoldsTheRegistry() = runTest {
        val building = CompletableDeferred<Unit>()
        val built = mutableListOf<FakeClusterSession>()
        val slow = ClusterSessionFactory { cluster, _ ->
            building.await()
            Outcome.Success<ManagedClusterSession>(FakeClusterSession(cluster.id).also { built += it })
        }
        val sessions = DefaultClusterSessions(slow, clusters, vault, CheckLocalNetwork(access)).apply { resume() }
        val load = launch { sessions.whileUnlocked { sessions.open(remote.id) } }
        runCurrent()

        val lock = launch { sessions.disposeAll() }
        runCurrent()
        assertTrue(lock.isCompleted, "the lock went ahead without waiting for the factory")
        assertTrue(load.isCompleted)
        assertTrue(built.isEmpty())
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), sessions.open(remote.id))
    }

    @Test
    fun atMostThreeSessionsStayOpenLeastRecentlyUsedClosedFirst() = runTest {
        val ids = (1..4).map { Fixtures.cluster(id = "c$it", endpoints = listOf("c$it.example.com")) }
        ids.forEach {
            clusters.save(it)
            vault.entries[it.vaultRef] = Fixtures.identity()
            sessions.open(it.id)
        }
        assertEquals(listOf("c4", "c3", "c2"), sessions.live.value.map { it.clusterId.value })
        assertTrue(factory.created.first().closed)
    }

    @Test
    fun disposeClosesOneSession() = runTest {
        sessions.open(remote.id)
        sessions.dispose(remote.id)
        assertTrue(factory.created.single().closed)
        assertTrue(sessions.live.value.isEmpty())
    }

    @Test
    fun aFactoryFailureIsTheAnswer() = runTest {
        factory.failure = TalosFailure.Unexpected("bad key")
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("bad key")), sessions.open(remote.id))
    }

    @Test
    fun endpointHostsAreReadFromEveryForm() {
        assertEquals("10.0.0.1", DefaultClusterSessions.hostOf("10.0.0.1"))
        assertEquals("10.0.0.1", DefaultClusterSessions.hostOf("10.0.0.1:50000"))
        assertEquals("fd00::1", DefaultClusterSessions.hostOf("[fd00::1]:50000"))
        assertEquals("fd00::1", DefaultClusterSessions.hostOf("fd00::1"))
        assertEquals("talos.lan", DefaultClusterSessions.hostOf("https://talos.lan:50000/"))
    }
}
