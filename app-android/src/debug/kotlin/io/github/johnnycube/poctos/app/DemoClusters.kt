package io.github.johnnycube.poctos.app

import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeClusterSession
import kotlinx.coroutines.flow.first
import kotlin.time.Duration.Companion.milliseconds

/**
 * Debug builds only: the three [DemoTalos] clusters, so the app can be explored without a Talos cluster.
 *
 * They are ordinary rows of the real, encrypted database, shown only after the real app lock opened the real vault.
 * Only their sessions are fake: [DemoClusterSessionFactory] serves scripted machines for the demo ids and hands every
 * other cluster to the gateway. The demo clusters have no vault entry and never ask for one, and their endpoints are
 * under `.invalid`, which never resolves (RFC 6761).
 */
object DemoClusters {
    val all: List<TalosCluster> get() = DemoTalos.clusters

    fun isDemo(cluster: TalosCluster): Boolean = DemoTalos.clusters.any { it.id == cluster.id }

    /**
     * Adds the demo clusters to an empty database. A database that holds any cluster is left alone, so the demo never
     * mixes with real clusters and never comes back after they were removed and a real one added.
     */
    suspend fun seedIfEmpty(clusters: ClusterRepository): Boolean {
        if (clusters.observeAll().first().isNotEmpty()) return false
        all.forEach { clusters.save(it) }
        return true
    }
}

/**
 * Sessions of the demo clusters from the `domain-testing` fakes, with a short delay per call so the activity indicator
 * and the per-row spinners can be seen. Every other cluster goes to [fallback], the gateway.
 */
class DemoClusterSessionFactory(private val fallback: ClusterSessionFactory) : ClusterSessionFactory {
    override suspend fun create(
        cluster: TalosCluster,
        identity: suspend () -> Outcome<VaultSecret.TalosIdentity>,
    ): Outcome<ManagedClusterSession> {
        if (!DemoClusters.isDemo(cluster)) return fallback.create(cluster, identity)
        val session = FakeClusterSession(cluster.id, latency = DEMO_LATENCY)
        DemoTalos.script(cluster.id, session)
        return Outcome.Success(session)
    }

    private companion object {
        val DEMO_LATENCY = 350.milliseconds
    }
}
