package io.github.johnnycube.poctos.app.platform

import io.github.johnnycube.poctos.data.vault.AtomicFiles
import io.github.johnnycube.poctos.domain.model.AppSettings
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.AppSettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Properties
import kotlin.coroutines.CoroutineContext

/**
 * The app's settings in a small properties file in `noBackupFilesDir` (never backed up, see [Storage]).
 *
 * Not in the database: what a setting says about the look of the app holds from the first frame, before the unlock and the
 * database. The file is read once, when the store is created. A write replaces the file in one step ([AtomicFiles]), so a
 * process that dies mid-write leaves the old file or the new one, and only then changes [settings]: the app never runs on a
 * value the next process would not see. A write that fails changes nothing and is reported, not thrown. No value is a secret.
 *
 * No file means a new install and the defaults. An unknown or missing size of rows reads as Compact, and so does a file that
 * cannot be read: the setting protects nothing.
 */
class FileAppSettingsStore(private val file: File, private val ioContext: CoroutineContext) : AppSettingsStore {
    private val state = MutableStateFlow(read())
    private val writes = Mutex()

    override val settings: StateFlow<AppSettings> = state.asStateFlow()

    override suspend fun setRowSize(size: RowSize): Outcome<Unit> = write { it.copy(rowSize = size) }

    private suspend fun write(change: (AppSettings) -> AppSettings): Outcome<Unit> =
        // One write at a time, so an older value never lands after a newer one.
        writes.withLock {
            val next = change(state.value)
            try {
                withContext(ioContext) { AtomicFiles.write(file, "$KEY_ROW_SIZE=${next.rowSize.name}\n".toByteArray()) }
            } catch (_: IOException) {
                return@withLock Outcome.Failure(TalosFailure.Unexpected(NOT_WRITTEN))
            } catch (_: SecurityException) {
                return@withLock Outcome.Failure(TalosFailure.Unexpected(NOT_WRITTEN))
            }
            state.value = next
            Outcome.Success(Unit)
        }

    /** Read on the thread that creates the store, the main thread at the start: a few bytes, and the first frame needs them. */
    private fun read(): AppSettings {
        val properties = Properties()
        try {
            AtomicFiles.read(file)?.let { properties.load(it.inputStream()) }
        } catch (_: IOException) {
            return AppSettings()
        } catch (_: IllegalArgumentException) {
            // A broken escape in the file.
            return AppSettings()
        }
        // Not getProperty: LiveWriteGuardTest takes that name for a read of the system's properties. These are the file's.
        val rowSize = properties[KEY_ROW_SIZE]
        return AppSettings(rowSize = RowSize.entries.firstOrNull { it.name == rowSize } ?: RowSize.DEFAULT)
    }

    private companion object {
        const val KEY_ROW_SIZE = "rowSize"

        /** No path and no exception text: neither helps the user, and paths stay out of the screen. */
        const val NOT_WRITTEN = "The settings could not be saved on this device"
    }
}
