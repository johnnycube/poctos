package io.github.johnnycube.poctos.domain.usecase.cluster

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.NodeName
import io.github.johnnycube.poctos.domain.port.ClusterRepository

/**
 * The entries of a stored cluster's talosconfig that poctos leaves out: endpoints it does not dial (`TalosCluster.usableEndpoints`),
 * such as `10.1`, then `nodes` that no call can name ([NodeName]), such as two addresses in one entry. The import refuses them; a
 * cluster that was stored with one still opens through the others, and its member list says which entry to fix. Without a usable
 * endpoint the list fails and that failure names the first, so the endpoints are not said twice.
 */
@Inject
class LoadUnusableEntries(private val clusters: ClusterRepository) {
    suspend operator fun invoke(id: ClusterId): List<String> {
        val cluster = clusters.find(id) ?: return emptyList()
        val usable = cluster.usableEndpoints
        return (if (usable.isEmpty()) emptyList() else cluster.endpoints - usable.toSet()) + cluster.nodes.filterNot(NodeName::isAskable)
    }
}
