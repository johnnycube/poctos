package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.db.SqlDriver
import io.github.johnnycube.poctos.domain.model.DatabaseState
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.LocalDatabase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** The files behind the database, its key and the note that a list was lost, as the platform keeps them. Blocking. */
interface DatabaseFiles {
    /** Reads or makes the key and returns a driver. Throws, and then has deleted nothing that could still be read. */
    fun open(): SqlDriver

    /** Deletes the database and its key. Throws when one of them stays. */
    fun delete()

    /** Whether a list was lost and the user not told yet. */
    fun listLost(): Boolean

    fun forgetLoss()

    /** Whether [error], thrown by [open] or by the first statements, can be gone at the next try. */
    fun mayPass(error: Throwable): Boolean

    /** Whether [error] says that the device has no secure hardware for the key. Then nothing of the app can help. */
    fun softwareKeysOnly(error: Throwable): Boolean
}

/** [LocalDatabase] on [files]. The adapters share [database], which is usable while [state] is open. */
class SqlLocalDatabase(private val files: DatabaseFiles, private val context: CoroutineContext) : LocalDatabase {
    private val driver = LazySqlDriver(files::open)
    val database: PoctosDatabase = PoctosDatabase(driver)

    private val mutex = Mutex()
    private val mutableState = MutableStateFlow<DatabaseState>(DatabaseState.Closed)
    private val mutableListLost = MutableStateFlow(false)
    private var generation = 0

    override val state: StateFlow<DatabaseState> = mutableState.asStateFlow()
    override val listLost: StateFlow<Boolean> = mutableListLost.asStateFlow()

    override suspend fun open() = withContext(NonCancellable) {
        mutex.withLock {
            if (mutableState.value is DatabaseState.Open) return@withLock
            mutableState.value = DatabaseState.Opening
            mutableState.value = withContext(context) {
                try {
                    driver.open()
                    mutableListLost.value = files.listLost()
                    DatabaseState.Open(++generation)
                } catch (e: Throwable) {
                    // A library that does not load is an Error, and ends in the same screen. The list may be gone already:
                    // after a lost key the new one can fail.
                    mutableListLost.value = files.listLost()
                    DatabaseState.Failed(files.mayPass(e), files.softwareKeysOnly(e))
                }
            }
        }
    }

    override suspend fun acknowledgeLoss() = mutex.withLock {
        withContext(context) {
            try {
                files.forgetLoss()
            } catch (_: Exception) {
                // Then the next start says it once more.
            }
        }
        mutableListLost.value = false
    }

    override suspend fun delete() = withContext(NonCancellable) {
        mutex.withLock {
            // Should it throw, the next unlock opens what is left, and who observed the old database looks again.
            mutableState.value = DatabaseState.Closed
            withContext(context) { driver.discard(files::delete) }
            mutableListLost.value = false
            mutableState.value = DatabaseState.Deleted
        }
    }
}

/**
 * [clusters] as screens may observe them: nothing before the database is open, none once the user started over, and the new
 * database's after that. So a screen's state outlives a reset without a look at a file that is gone.
 */
class OpenedClusterRepository(
    private val clusters: ClusterRepository,
    private val database: LocalDatabase,
) : ClusterRepository by clusters {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeAll(): Flow<List<TalosCluster>> = database.state.flatMapLatest { state ->
        when (state) {
            is DatabaseState.Open -> clusters.observeAll()
            DatabaseState.Deleted -> flowOf(emptyList())
            DatabaseState.Closed, DatabaseState.Opening, is DatabaseState.Failed -> emptyFlow()
        }
    }
}
