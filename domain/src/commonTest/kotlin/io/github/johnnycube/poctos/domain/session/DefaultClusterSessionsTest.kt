package io.github.johnnycube.poctos.domain.session

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessionFactory
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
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
