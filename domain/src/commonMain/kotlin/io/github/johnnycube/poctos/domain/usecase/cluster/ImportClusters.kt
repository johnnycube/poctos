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
import io.github.johnnycube.poctos.domain.port.IdGenerator
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.time.Clock

/**
 * Stores the chosen contexts of a reviewed talosconfig, one cluster each. The identity goes to the vault
 * and the row to the database ([ClusterStore]); the row holds no secret, only the CA (public, pinned here) and what the
 * certificate says about itself.
 *
 * A context is stored whole or not at all, also when a lock cancels the import or a store fails; the contexts after it are then not
 * started, so a lock can leave the first of several contexts imported.
 *
 * Contexts with a blocking issue are refused as a whole: the review never offers them, and a caller that passes one gets
 * a failure instead of a half import.
 */
@Inject
class ImportClusters(
    private val store: ClusterStore,
    private val ids: IdGenerator,
    private val clock: Clock,
) {
    /** Whether the clusters are stored through [store], whose lock the sweep after an unlock takes; for the app's graph test. */
    fun storesThrough(store: ClusterStore): Boolean = this.store === store

    /**
     * [onStored] hears the name of each context as soon as it is stored, on the caller's dispatcher and also when the
     * caller was cancelled meanwhile: after a lock it is the only answer there is (P2-24).
     */
    suspend operator fun invoke(contexts: List<ContextPreview>, onStored: (String) -> Unit = {}): Outcome<List<ClusterId>> {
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
            // A lock cancels the import between contexts, never inside one, and what was stored is told even then.
            currentCoroutineContext().ensureActive()
            val stored = withContext(NonCancellable) {
                store.store(cluster, VaultSecret.TalosIdentity(credentials.certificatePem, credentials.privateKeyPem))
                    .also { if (it is Outcome.Success) onStored(context.name) }
            }
            // NonCancellable returns without a check: a caller cancelled meanwhile (the import screen was reset by the
            // lock) gets no failure to show after the unlock and no success to navigate on.
            currentCoroutineContext().ensureActive()
            if (stored is Outcome.Failure) return stored
            imported += cluster.id
        }
        return Outcome.Success(imported)
    }
}
