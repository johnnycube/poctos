package io.github.johnnycube.poctos.app.platform

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import io.github.johnnycube.poctos.data.db.DatabaseFiles
import io.github.johnnycube.poctos.data.db.SqlCipherDatabases
import io.github.johnnycube.poctos.data.db.SqlLocalDatabase
import io.github.johnnycube.poctos.data.vault.AtomicFiles
import io.github.johnnycube.poctos.data.vault.DatabaseKeyStore
import io.github.johnnycube.poctos.data.vault.InsecureKeystoreException
import io.github.johnnycube.poctos.data.vault.KeyUnreadableException
import io.github.johnnycube.poctos.data.vault.KeystoreWrappingKey
import io.github.johnnycube.poctos.data.vault.SoftwareKeyPolicy
import io.github.johnnycube.poctos.data.vault.StorageUnavailableException
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.IOException

/** Where the app keeps its files. All in `noBackupFilesDir`, credential-encrypted storage, never backed up. */
object Storage {
    fun vaultFile(context: Context): File = context.noBackupFilesDir.resolve("vault/credentials.bin")

    fun databaseKeyFile(context: Context): File = context.noBackupFilesDir.resolve("database.key")

    /** There while a lost cluster list was not told to the user. Empty. */
    fun lossNoteFile(context: Context): File = context.noBackupFilesDir.resolve("cluster-list-lost")

    /** The app's own settings, no secret among them and not encrypted: they hold before the unlock. */
    fun appSettingsFile(context: Context): File = context.noBackupFilesDir.resolve("settings/app.properties")

    fun database(context: Context): SqlLocalDatabase = SqlLocalDatabase(databaseFiles(context), Dispatchers.IO)

    internal fun databaseFiles(context: Context): DatabaseFiles = KeyedDatabaseFiles(
        keys = DatabaseKeyStore(
            databaseKeyFile(context),
            KeystoreWrappingKey(
                context,
                KeystoreWrappingKey.DATABASE_ALIAS,
                userAuthentication = false,
                softwareKeys = SoftwareKeyPolicy.allowWhenDebuggable(context),
            ),
        ),
        lossNote = lossNoteFile(context),
        database = object : KeyedDatabase {
            override fun open(key: ByteArray): SqlDriver = SqlCipherDatabases.open(context, key)

            override fun exists(): Boolean = SqlCipherDatabases.exists(context)

            override fun delete() {
                SqlCipherDatabases.delete(context)
                AtomicFiles.syncDirectory(context.noBackupFilesDir)
            }

            override fun mayPass(error: Throwable): Boolean = SqlCipherDatabases.mayPass(error)
        },
    )
}

/** The database file as its key's owner needs it. A test plays it on the JVM. */
internal interface KeyedDatabase {
    fun open(key: ByteArray): SqlDriver

    /** True also when that cannot be told. */
    fun exists(): Boolean

    fun delete()

    fun mayPass(error: Throwable): Boolean
}

/**
 * The database, its key and the note of a loss, in an order in which the process may end anywhere (spec, "Persistence").
 *
 * A lost key: the note, then the database goes, then the new key is written. Until that last step the old blob is there and
 * the next start proves the loss again, so no new key ever stands beside an old database.
 *
 * A reset: the database, then its key, then a note of an earlier loss. A key without a database opens an empty one.
 */
internal class KeyedDatabaseFiles(
    private val keys: DatabaseKeyStore,
    private val lossNote: File,
    private val database: KeyedDatabase,
) : DatabaseFiles {
    override fun open(): SqlDriver {
        val key = keys.obtain { hadKey ->
            // Neither a key nor a database: the first start, or a reset that was cut off after its last file.
            if (hadKey || database.exists()) {
                AtomicFiles.write(lossNote, ByteArray(0))
                database.delete()
            }
        }
        return try {
            database.open(key)
        } finally {
            key.fill(0)
        }
    }

    override fun delete() {
        database.delete()
        keys.delete()
        forgetLoss()
    }

    override fun listLost(): Boolean = lossNote.exists()

    override fun forgetLoss() = AtomicFiles.delete(lossNote)

    override fun mayPass(error: Throwable): Boolean = when (error) {
        is KeyUnreadableException -> false
        is StorageUnavailableException, is IOException -> true
        is InsecureKeystoreException -> false
        else -> database.mayPass(error)
    }

    override fun softwareKeysOnly(error: Throwable): Boolean = error is InsecureKeystoreException
}
