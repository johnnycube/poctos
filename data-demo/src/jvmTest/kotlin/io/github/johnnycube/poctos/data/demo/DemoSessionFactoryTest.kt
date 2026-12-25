package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import io.github.johnnycube.poctos.domain.usecase.cluster.ImportClusters
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DemoSessionFactoryTest {
    /** The whole way through the real session gate: no vault, no gateway, no name looked up, also where the phone guards its network. */
    @Test
    fun theDemoOpensWithoutTheVaultTheGatewayOrALookup() = runTest {
        val kit = DemoKit(this)
        kit.network.permission = LocalNetworkPermission.DENIED
        val session = kit.session()
        assertEquals(ClusterId.DEMO, session.clusterId)
        assertEquals(6, session.members(null).value().size)
        assertEquals(0, kit.vault.reads, "the demo has no vault entry")
        assertTrue(kit.vault.entries.isEmpty())
        assertTrue(kit.gateway.created.isEmpty())
        assertEquals(emptyList(), kit.network.lookups.filterNot { it.endsWith(".invalid") })
    }

    /** The gate is the same for the demo: a locked app opens nothing. */
    @Test
    fun aLockedAppOpensNoDemo() = runTest {
        val kit = DemoKit(this)
        kit.vault.lock()
        assertEquals(TalosFailure.VaultLocked, assertIs<Outcome.Failure>(kit.sessions.open(ClusterId.DEMO)).failure)
    }

    /** A real cluster that looks like the demo in everything but its id is the gateway's, with its key. */
    @Test
    fun aClusterThatOnlyLooksLikeTheDemoGoesToTheGateway() = runTest {
        val kit = DemoKit(this)
        val twin = kit.row.copy(id = ClusterId("8c1f7a52"))
        kit.clusters.save(twin)
        kit.vault.put(twin.vaultRef, Fixtures.identity())
        assertEquals(twin.id, kit.sessions.open(twin.id).value().clusterId)
        assertEquals(listOf(twin.id), kit.gateway.created.map { it.clusterId })
        assertEquals(1, kit.gateway.identitiesRead)
        kit.session()
        assertEquals(1, kit.gateway.created.size)
    }

    /** Whatever a talosconfig calls itself, its cluster gets an id of its own: also with the demo's names, endpoints and fingerprint. */
    @Test
    fun anImportNeverBecomesTheDemo() = runTest {
        val kit = DemoKit(this)
        val import = ImportClusters(ClusterStore(kit.clusters, kit.vault), SequentialIds("id-"), kit.clock)
        val contexts = listOf(kit.row.id.value, kit.row.name).map {
            Fixtures.context(it, endpoints = kit.row.endpoints).copy(nodes = kit.row.nodes, caFingerprint = kit.row.caFingerprint)
        }
        val imported = import(contexts).value()
        assertEquals(2, imported.size)
        assertTrue(imported.none { it.isDemo })
        assertEquals(kit.row, kit.clusters.find(ClusterId.DEMO), "the demo's row is as it was")
        imported.forEach { kit.sessions.open(it).value() }
        assertEquals(imported, kit.gateway.created.map { it.clusterId })
    }

    @Test
    fun theDemoTakesTheTicketsOfItsOneWindow() = runTest {
        val kit = DemoKit(this)
        assertTrue(kit.factory.sendsOnlyTicketsOf(kit.authority.window))
        assertFalse(kit.factory.sendsOnlyTicketsOf(DemoKit(this).authority.window))
    }
}
