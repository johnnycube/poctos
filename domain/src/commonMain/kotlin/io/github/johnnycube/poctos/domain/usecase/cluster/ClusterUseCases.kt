package io.github.johnnycube.poctos.domain.usecase.cluster

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.port.TalosconfigReader
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** The stored clusters, by name. */
@Inject
class ObserveClusters(private val clusters: ClusterRepository) {
    operator fun invoke(): Flow<List<TalosCluster>> = clusters.observeAll()
}

/**
 * Reads a talosconfig for the review. Adds what only the stored clusters know: a context whose name and CA are already
 * stored is marked, so a second import of the same file does not silently duplicate it.
 */
@Inject
class PreviewTalosconfig(private val reader: TalosconfigReader, private val clusters: ClusterRepository) {
    suspend operator fun invoke(source: TalosconfigText): Outcome<TalosconfigPreview> = when (val read = reader.read(source)) {
        is Outcome.Failure -> read
        is Outcome.Success -> {
            val stored = clusters.observeAll().first().map { it.name to it.caFingerprint }.toSet()
            Outcome.Success(
                read.value.copy(
                    contexts = read.value.contexts.map { context ->
                        if (context.name to context.caFingerprint in stored) {
                            context.copy(issues = context.issues + ImportIssue.ALREADY_IMPORTED)
                        } else {
                            context
                        }
                    },
                ),
            )
        }
    }
}

/**
 * Whether the vault is locked. The add flow holds a pasted talosconfig in memory while the user reviews it and drops it
 * when the app locks, because its ViewModel outlives the lock screen.
 */
@Inject
class ObserveVaultState(private val vault: CredentialVault) {
    operator fun invoke(): StateFlow<VaultState> = vault.state
}

/**
 * Removes a cluster and everything that belongs to it: its write window and its session first (no write may leave and no
 * connection may outlive it), then its vault entry, then its row. Works while the vault is locked, because deleting a vault entry
 * needs no key. A cluster that comes again under the same id, as the demo does, so finds no window open.
 *
 * What polls or follows a write may open the cluster once more before its row is gone, and that client would keep the key in
 * memory; a prompt answered in that moment may open the window. So both are closed again at the end, also when the removal fails
 * or is cancelled: without the row nothing opens them, as the sessions and `OpenWriteWindow` both ask for it.
 */
@Inject
class RemoveCluster(
    private val clusters: ClusterRepository,
    private val vault: CredentialVault,
    private val sessions: ClusterSessions,
    private val window: WriteWindow,
) {
    suspend operator fun invoke(id: ClusterId) {
        window.close(id)
        sessions.dispose(id)
        try {
            clusters.find(id)?.let { vault.delete(it.vaultRef) }
            clusters.remove(id)
        } finally {
            window.close(id)
            withContext(NonCancellable) { sessions.dispose(id) }
        }
    }
}
