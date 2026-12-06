package io.github.johnnycube.poctos.app

import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.session.DefaultClusterSessions
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessionFactory
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMembers
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The debug build's demo clusters run through the real session gate; everything else goes to the gateway. */
class DemoClustersTest {
    private val clusters = FakeClusterRepository()
    private val vault = FakeCredentialVault()
    private val gateway = FakeClusterSessionFactory()
    private val sessions = DefaultClusterSessions(
        factory = BuildVariant.clusterSessionFactory(gateway),
        clusters = clusters,
        vault = vault,
        localNetwork = CheckLocalNetwork(FakeLocalNetworkAccess()),
    )

    @Test
    fun `an empty database gets the demo clusters, a used one does not`() = runTest {
        assertTrue(DemoClusters.seedIfEmpty(clusters))
        assertEquals(DemoTalos.clusters.map { it.id }.toSet(), clusters.all.map { it.id }.toSet())
        assertFalse(DemoClusters.seedIfEmpty(clusters))
    }

    @Test
    fun `a demo cluster answers from the fakes without touching the vault or the gateway`() = runTest {
        DemoClusters.seedIfEmpty(clusters)
        val members = assertIs<Outcome.Success<*>>(LoadMembers(sessions, clusters)(DemoTalos.homelab.id))
        assertEquals(5, (members.value as List<*>).size)
        assertEquals(0, vault.reads)
        assertTrue(gateway.created.isEmpty())
    }

    @Test
    fun `the offline demo cluster fails like an unreachable one`() = runTest {
        DemoClusters.seedIfEmpty(clusters)
        assertEquals(
            Outcome.Failure(TalosFailure.Unreachable("connection refused")),
            LoadMembers(sessions, clusters)(DemoTalos.offline.id),
        )
    }

    @Test
    fun `every other cluster goes to the gateway with its vault identity`() = runTest {
        val real = Fixtures.cluster(id = "real")
        clusters.save(real)
        vault.put(real.vaultRef, Fixtures.identity())
        LoadMembers(sessions, clusters)(real.id)
        assertEquals(1, gateway.created.size)
        assertEquals(1, vault.reads)
    }
}
