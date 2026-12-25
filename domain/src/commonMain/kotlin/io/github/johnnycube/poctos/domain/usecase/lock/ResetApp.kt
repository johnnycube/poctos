package io.github.johnnycube.poctos.domain.usecase.lock

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.DatabaseState
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.port.LocalDatabase
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Starts over, because the vault or the database can no longer be opened: every cluster, its key and the log of the writes
 * go. It reads nothing of what it deletes, so it works when neither opens.
 *
 * The database goes first and the vault last. A process that ends in between leaves keys without a cluster, which the sweep
 * after the next unlock takes, or a vault that still does not open, for which the lock screen offers the reset again. The
 * other way round would leave clusters that can never connect. A step that fails stops it, for the same reason.
 */
@Inject
class ResetApp(
    private val sessions: ClusterSessions,
    private val writeWindow: WriteWindow,
    private val store: ClusterStore,
    private val database: LocalDatabase,
    private val vault: CredentialVault,
) {
    suspend operator fun invoke(): Outcome<Unit> = withContext(NonCancellable) {
        writeWindow.closeAll()
        sessions.disposeAll()
        // detekt: inside NonCancellable, so a cancellation here is a store's own, and the reset is incomplete.
        @Suppress("SuspendFunSwallowedCancellation")
        try {
            store.whileNothingIsStored {
                database.delete()
                vault.reset()
            }
            Outcome.Success(Unit)
        } catch (_: Exception) {
            Outcome.Failure(TalosFailure.ResetIncomplete)
        }
    }
}

/**
 * Whether the unlocked app may start over now: only while the last try to open the database says that the next one cannot
 * work either, and a new database could. Not while a try runs, which may open it. Asked when the user said yes, as the question may have stood there
 * while that changed. The lock screen's reset does not ask: the vault is its reason, and the database is not open there.
 */
@Inject
class MayStartOver(private val database: LocalDatabase) {
    operator fun invoke(): Boolean = database.state.value == DatabaseState.Failed(mayPass = false)
}
