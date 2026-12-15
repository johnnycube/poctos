package io.github.johnnycube.poctos.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.zacsweers.metro.createGraphFactory
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The import and the sweep after an unlock share one store, so one lock (P2-32, the security review's M1). With a store
 * each, a sweep between an import's two halves would delete the key of a cluster whose row comes a moment later.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ClusterStoreWiringTest {
    private val graph = createGraphFactory<AppGraph.Factory>().create(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun theImportAndTheSweepShareOneStoreOnTheGraphsVaultAndRepository() {
        val store = graph.clusterStore
        assertSame(store, graph.clusterStore)
        assertTrue("the import stores through it", graph.importClusters.storesThrough(store))
        assertTrue("the lock sweeps through it", graph.appLock.runsAfterUnlock(store::removeLeftBehind))
        assertTrue("on the graph's repository and vault", store.keeps(graph.clusterRepository, graph.credentialVault))

        // The checks tell another store apart.
        val other = ClusterStore(graph.clusterRepository, graph.credentialVault)
        assertFalse(graph.importClusters.storesThrough(other))
        assertFalse(graph.appLock.runsAfterUnlock(other::removeLeftBehind))
    }
}
