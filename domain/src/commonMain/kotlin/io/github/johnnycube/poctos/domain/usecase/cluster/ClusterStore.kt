package io.github.johnnycube.poctos.domain.usecase.cluster

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.CredentialVault
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A new cluster's two halves, its key in the vault and its row in the database, kept together (P2-32). The two stores
 * share no transaction, so a private key could stay in the vault with no cluster to name or remove it:
 * [store] takes back what it put when the rest fails, and [removeLeftBehind] removes what a process that ended in between,
 * or a vault file that could not be written a second time, left there.
 *
 * One for the app: both hold its lock, so the sweep never sees an import between its two halves.
 */
@Inject
@SingleIn(AppScope::class)
class ClusterStore(private val clusters: ClusterRepository, private val vault: CredentialVault) {
    private val mutex = Mutex()

    /**
     * Stores [cluster] whole or not at all, also for a caller that is cancelled meanwhile: first its identity, then its
     * row, so a row never stands without its key. Whatever fails, as an exception too, is a failure without the cause's
     * text, which may quote the row.
     */
    suspend fun store(cluster: TalosCluster, identity: VaultSecret.TalosIdentity): Outcome<Unit> = withContext(NonCancellable) {
        mutex.withLock {
            var whole = false
            try {
                val put = vault.put(cluster.vaultRef, identity)
                if (put is Outcome.Success) {
                    clusters.save(cluster)
                    whole = true
                }
                put
            } catch (_: Exception) {
                Outcome.Failure(TalosFailure.Unexpected("the cluster could not be stored"))
            } finally {
                if (!whole) takeBack(cluster)
            }
        }
    }

    /** The row first: should the save have failed after it wrote, no row may stay without its key. Each on its own. */
    private suspend fun takeBack(cluster: TalosCluster) {
        quietly { clusters.remove(cluster.id) }
        quietly { vault.delete(cluster.vaultRef) }
    }

    /**
     * Deletes the vault's cluster identities that no stored cluster names. Run after every unlock. It needs no key, and a
     * failure, of the database above all, deletes nothing: the next unlock tries again.
     */
    suspend fun removeLeftBehind() = mutex.withLock {
        quietly {
            val entries = vault.refs().filter(VaultRef::isClusterIdentity)
            if (entries.isEmpty()) return@quietly
            val named = clusters.observeAll().first().mapTo(mutableSetOf()) { it.vaultRef }
            entries.filterNot { it in named }.forEach { vault.delete(it) }
        }
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            // What is left behind goes with the next unlock's removeLeftBehind. Only the caller's own end goes on.
            currentCoroutineContext().ensureActive()
        }
    }
}
