package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.IdentitySummary
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** [ClusterRepository] on the `cluster` table. Saving is an upsert that updates the row in place. */
class SqlClusterRepository(
    database: PoctosDatabase,
    private val context: CoroutineContext,
) : ClusterRepository {
    private val queries = database.clusterQueries

    override fun observeAll(): Flow<List<TalosCluster>> =
        queries.selectAll().asFlow().mapToList(context).map { rows -> rows.map(::cluster) }

    override suspend fun find(id: ClusterId): TalosCluster? = withContext(context) {
        queries.selectById(id.value).executeAsOneOrNull()?.let(::cluster)
    }

    override suspend fun save(cluster: TalosCluster): Unit = withContext(context) {
        queries.upsert(
            id = cluster.id.value,
            name = cluster.name,
            endpoints = Codecs.list(cluster.endpoints),
            nodes = Codecs.list(cluster.nodes),
            ca_pem = cluster.caPem,
            ca_sha256 = cluster.caFingerprint.sha256Hex,
            roles = Codecs.list(cluster.identity.roles.names),
            certificate_not_after = cluster.identity.notAfter?.let(Codecs::nanos),
            key_algorithm = cluster.identity.keyAlgorithm.name,
            added_at = Codecs.nanos(cluster.addedAt),
        )
    }

    override suspend fun remove(id: ClusterId): Unit = withContext(context) {
        queries.deleteById(id.value)
    }

    private fun cluster(row: Cluster): TalosCluster = TalosCluster(
        id = ClusterId(row.id),
        name = row.name,
        endpoints = Codecs.list(row.endpoints),
        nodes = Codecs.list(row.nodes),
        caPem = row.ca_pem,
        caFingerprint = CaFingerprint(row.ca_sha256),
        identity = IdentitySummary(
            roles = TalosRoles.fromOrganizations(Codecs.list(row.roles)),
            notAfter = row.certificate_not_after?.let(Codecs::instant),
            keyAlgorithm = Codecs.enumOr(row.key_algorithm, KeyAlgorithm.UNKNOWN),
        ),
        addedAt = Codecs.instant(row.added_at),
    )
}
