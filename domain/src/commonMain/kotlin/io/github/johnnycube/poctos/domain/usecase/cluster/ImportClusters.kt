package io.github.johnnycube.poctos.domain.usecase.cluster

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ContextPreview
import io.github.johnnycube.poctos.domain.model.IdentitySummary
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.port.IdGenerator
import kotlin.time.Clock

/**
 * Stores the chosen contexts of a reviewed talosconfig, one cluster each. The identity goes to the vault first and the
 * row only after it, so a failure never leaves a cluster without its credentials; the row holds no secret, only the CA
 * (public, pinned here) and what the certificate says about itself.
 *
 * Contexts with a blocking issue are refused as a whole: the review never offers them, and a caller that passes one gets
 * a failure instead of a half import.
 */
@Inject
class ImportClusters(
    private val clusters: ClusterRepository,
    private val vault: CredentialVault,
    private val ids: IdGenerator,
    private val clock: Clock,
) {
    suspend operator fun invoke(contexts: List<ContextPreview>): Outcome<List<ClusterId>> {
        if (contexts.isEmpty()) return Outcome.Success(emptyList())
        contexts.firstOrNull { !it.importable }?.let {
            return Outcome.Failure(TalosFailure.InvalidTalosconfig("context \"${it.name}\" cannot be imported"))
        }
        val imported = mutableListOf<ClusterId>()
        for (context in contexts) {
            val credentials = checkNotNull(context.credentials)
            val cluster = TalosCluster(
                id = ClusterId(ids.newId()),
                name = context.name,
                endpoints = context.endpoints,
                nodes = context.nodes,
                caPem = credentials.caPem,
                caFingerprint = checkNotNull(context.caFingerprint),
                identity = IdentitySummary(
                    roles = context.roles,
                    notAfter = context.certificate?.notAfter,
                    keyAlgorithm = context.certificate?.keyAlgorithm ?: KeyAlgorithm.UNKNOWN,
                ),
                addedAt = clock.now(),
            )
            val stored = vault.put(cluster.vaultRef, VaultSecret.TalosIdentity(credentials.certificatePem, credentials.privateKeyPem))
            if (stored is Outcome.Failure) return stored
            clusters.save(cluster)
            imported += cluster.id
        }
        return Outcome.Success(imported)
    }
}
