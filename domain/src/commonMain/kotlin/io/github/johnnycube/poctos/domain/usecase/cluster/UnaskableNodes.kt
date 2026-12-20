package io.github.johnnycube.poctos.domain.usecase.cluster

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.NodeName
import io.github.johnnycube.poctos.domain.port.ClusterRepository

/**
 * The `nodes` of a stored cluster that no call can name ([NodeName]), such as two addresses in one entry. The import refuses them; a
 * cluster that was stored with one still opens, asks its other nodes and the endpoint, and its member list says which entry to fix.
 */
@Inject
class LoadUnaskableNodes(private val clusters: ClusterRepository) {
    suspend operator fun invoke(id: ClusterId): List<String> = clusters.find(id)?.nodes.orEmpty().filterNot(NodeName::isAskable)
}
