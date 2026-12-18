package io.github.johnnycube.poctos.app

import io.github.johnnycube.poctos.app.lock.LockState
import io.github.johnnycube.poctos.domain.model.DatabaseState
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What the debug build adds to the graph: the [DemoClusters], served in front of the gateway's session factory so the
 * UI can be explored without a cluster. Every other cluster goes to the gateway.
 */
internal object BuildVariant {
    fun clusterSessionFactory(gateway: ClusterSessionFactory): ClusterSessionFactory = DemoClusterSessionFactory(fallback = gateway)

    /** After the first unlock of the process, never before: the demo goes through the real lock like everything else. */
    fun onCreate(application: PoctosApplication) {
        val graph = application.graph
        MainScope().launch {
            graph.appLock.state.first { it == LockState.Unlocked }
            graph.localDatabase.state.first { it is DatabaseState.Open }
            DemoClusters.seedIfEmpty(graph.clusterRepository)
        }
    }
}
