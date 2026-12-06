package io.github.johnnycube.poctos.data.db

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Opens the encrypted database with SQLCipher (owner decision in docs/decisions/0001, wiring in 0003).
 *
 * The 32-byte key comes from the data-vault's database key store, which unwraps it with a Keystore key that needs an
 * unlocked device but no user authentication: the database holds no credentials, and an app that cannot read its
 * cluster list before the lock screen would show nothing behind it.
 */
object SqlCipherDatabases {
    const val FILE_NAME: String = "poctos.db"

    private const val KEY_BYTES = 32

    @Volatile
    private var libraryLoaded = false

    /**
     * Returns a driver whose connections all have foreign keys and `secure_delete` on, in `noBackupFilesDir`.
     *
     * [key] is copied into SQLCipher's raw key form, `x'<64 hex>'`, which skips the PBKDF2 step meant for passwords;
     * the caller wipes its own copy. The factory keeps the raw key for reopening, so the driver lives in the app
     * graph once and is closed only with the process.
     */
    fun open(context: Context, key: ByteArray): SqlDriver {
        require(key.size == KEY_BYTES) { "the database key must be 32 bytes" }
        loadLibrary()
        val schema = PoctosDatabase.Schema
        return AndroidSqliteDriver(
            schema = schema,
            context = context,
            // SQLCipher's open helper ignores useNoBackupDirectory and would put a relative name into the backed-up
            // databases directory; Context.getDatabasePath takes an absolute path as it is.
            name = context.noBackupFilesDir.resolve(FILE_NAME).absolutePath,
            factory = SupportOpenHelperFactory(rawKey(key)),
            callback = object : AndroidSqliteDriver.Callback(schema) {
                override fun onConfigure(db: SupportSQLiteDatabase) {
                    super.onConfigure(db)
                    db.setForeignKeyConstraintsEnabled(true)
                    db.query("PRAGMA secure_delete = ON").close()
                }
            },
        )
    }

    /** Deletes the database file, for example after the key was lost and the content cannot be read any more. */
    fun delete(context: Context) {
        context.deleteDatabase(FILE_NAME)
        val directory = context.noBackupFilesDir
        listOf("", "-journal", "-wal", "-shm").forEach { suffix -> directory.resolve(FILE_NAME + suffix).delete() }
    }

    internal fun rawKey(key: ByteArray): ByteArray {
        val hex = "0123456789abcdef"
        val out = ByteArray(key.size * 2 + 3)
        out[0] = 'x'.code.toByte()
        out[1] = '\''.code.toByte()
        key.forEachIndexed { index, byte ->
            val value = byte.toInt() and 0xff
            out[2 + index * 2] = hex[value ushr 4].code.toByte()
            out[3 + index * 2] = hex[value and 0x0f].code.toByte()
        }
        out[out.size - 1] = '\''.code.toByte()
        return out
    }

    @Synchronized
    private fun loadLibrary() {
        if (!libraryLoaded) {
            System.loadLibrary("sqlcipher")
            libraryLoaded = true
        }
    }
}
