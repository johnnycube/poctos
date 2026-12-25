package io.github.johnnycube.poctos.app.platform

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteAccessPermException
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.database.sqlite.SQLiteOutOfMemoryException
import android.database.sqlite.SQLiteReadOnlyDatabaseException
import android.database.sqlite.SQLiteTableLockedException
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.data.db.SqlLocalDatabase
import io.github.johnnycube.poctos.data.vault.InsecureKeystoreException
import io.github.johnnycube.poctos.data.vault.KeystoreWrappingKey
import io.github.johnnycube.poctos.data.vault.StorageUnavailableException
import io.github.johnnycube.poctos.data.vault.WrappingKeyInvalidatedException
import io.github.johnnycube.poctos.domain.model.DatabaseState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreException
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.Security
import java.security.UnrecoverableKeyException
import java.security.cert.Certificate
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the app builds itself, with the app's own arguments: the classes behind it have tests with arguments of their own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class StorageWiringTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun removeKeystore() = Security.removeProvider(OneKeyProvider.NAME)

    /** SQLCipher's own types, which the app does not compile against. */
    private fun sqlCipher(name: String): Throwable =
        Class.forName("net.zetetic.database.$name").getConstructor(String::class.java).newInstance("test") as Throwable

    @Test
    fun `an error of the storage, the Keystore or the memory may pass`() {
        val files = Storage.databaseFiles(context)
        listOf(
            StorageUnavailableException("no answer"),
            IOException("disk"),
            SQLiteDiskIOException("disk"),
            SQLiteFullException("full"),
            SQLiteCantOpenDatabaseException("too many files"),
            SQLiteDatabaseLockedException("locked"),
            SQLiteTableLockedException("locked"),
            SQLiteAccessPermException("no access"),
            SQLiteReadOnlyDatabaseException("read only"),
            SQLiteOutOfMemoryException("memory"),
            OutOfMemoryError("memory"),
            sqlCipher("CursorWindowAllocationException"),
            UnsatisfiedLinkError("sqlcipher"),
        ).forEach { error -> assertTrue(files.mayPass(error), "$error") }
    }

    /** These offer to start over, so nothing that can pass may be among them. */
    @Test
    fun `an error of the database itself lasts`() {
        val files = Storage.databaseFiles(context)
        listOf(
            sqlCipher("sqlcipher.SQLiteNotADatabaseException"),
            SQLiteDatabaseCorruptException("malformed"),
            SQLiteConstraintException("a migration"),
            SQLiteException("no such column"),
            IllegalStateException("a migration"),
        ).forEach { error -> assertFalse(files.mayPass(error), "$error") }
    }

    /** No try and no new database gives the device other hardware. */
    @Test
    fun `software keys last, and are told apart from a broken database`() {
        val files = Storage.databaseFiles(context)
        val software = InsecureKeystoreException("software")
        assertFalse(files.mayPass(software))
        assertTrue(files.softwareKeysOnly(software))
        listOf(StorageUnavailableException("no answer"), SQLiteException("no such column"), IOException("disk"))
            .forEach { error -> assertFalse(files.softwareKeysOnly(error), "$error") }
    }

    /** Only Android's own words for a lost key delete anything. In other words it deletes nothing, but there is a way out. */
    @Test
    fun `a key that cannot be recovered is a loss, lasting or passing by what Android says`() {
        val keystore = OneKeyProvider(missing = 0).also(Security::addProvider)
        val blob = byteArrayOf(12) + ByteArray(12 + 48)
        val files = context.noBackupFilesDir
        val database = files.resolve("poctos.db")
        val service = UnrecoverableKeyException("Failed to obtain information about key").apply { initCause(KeyStoreException("busy")) }
        fun opened(error: UnrecoverableKeyException): SqlLocalDatabase {
            Storage.databaseKeyFile(context).writeBytes(blob)
            database.writeBytes(byteArrayOf(1))
            keystore.error = error
            return Storage.database(context).also { runBlocking { it.open() } }
        }
        listOf(service to true, UnrecoverableKeyException("Key algorithm unknown") to false, UnrecoverableKeyException() to false)
            .forEach { (error, mayPass) ->
                val local = opened(error)
                assertEquals(DatabaseState.Failed(mayPass), local.state.value, "$error")
                assertFalse(local.listLost.value, "$error")
                assertTrue(database.exists(), "$error")
                assertContentEquals(blob, Storage.databaseKeyFile(context).readBytes(), "$error")
            }
        // Here a new key would come now, which this Keystore cannot make.
        assertTrue(opened(UnrecoverableKeyException("User changed or deleted their auth credentials")).listLost.value)
        assertFalse(database.exists())
    }

    private fun appsKey() = KeystoreWrappingKey(context, "poctos.test", userAuthentication = false)

    /** Android 11 also says "no such key" while its service is gone, so the app itself must look twice there. */
    @Test
    @Config(sdk = [30])
    fun `on Android 11 the app looks for a missing key twice`() {
        val keystore = OneKeyProvider(missing = 1).also(Security::addProvider)
        appsKey().decryptCipher(ByteArray(12))
        assertEquals(2, keystore.looks)
        keystore.missing = Int.MAX_VALUE
        assertFailsWith<WrappingKeyInvalidatedException> { appsKey().decryptCipher(ByteArray(12)) }
        assertEquals(4, keystore.looks)
    }

    @Test
    fun `later a missing key is missing`() {
        val keystore = OneKeyProvider(missing = 1).also(Security::addProvider)
        assertFailsWith<WrappingKeyInvalidatedException> { appsKey().decryptCipher(ByteArray(12)) }
        assertEquals(1, keystore.looks)
    }
}

/** An AndroidKeyStore with one key, which it says is not there the first [missing] times. */
private class OneKeyProvider(var missing: Int) : Provider(NAME, 1.0, "a Keystore for a test") {
    var looks = 0
    var error: UnrecoverableKeyException? = null

    init {
        putService(
            object : Service(this, "KeyStore", KeystoreWrappingKey.ANDROID_KEYSTORE, Spi::class.java.name, null, null) {
                override fun newInstance(constructorParameter: Any?): Any = Spi()
            },
        )
    }

    private inner class Spi : KeyStoreSpi() {
        override fun engineGetKey(alias: String?, password: CharArray?): Key? {
            looks++
            error?.let { throw it }
            return if (missing-- > 0) null else SecretKeySpec(ByteArray(32), "AES")
        }

        override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit

        override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null

        override fun engineGetCertificate(alias: String?): Certificate? = null

        override fun engineGetCreationDate(alias: String?): Date? = null

        override fun engineSetKeyEntry(alias: String?, key: Key?, password: CharArray?, chain: Array<out Certificate>?) = Unit

        override fun engineSetKeyEntry(alias: String?, key: ByteArray?, chain: Array<out Certificate>?) = Unit

        override fun engineSetCertificateEntry(alias: String?, cert: Certificate?) = Unit

        override fun engineDeleteEntry(alias: String?) = Unit

        override fun engineAliases(): Enumeration<String> = Collections.emptyEnumeration()

        override fun engineContainsAlias(alias: String?): Boolean = false

        override fun engineSize(): Int = 0

        override fun engineIsKeyEntry(alias: String?): Boolean = false

        override fun engineIsCertificateEntry(alias: String?): Boolean = false

        override fun engineGetCertificateAlias(cert: Certificate?): String? = null

        override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
    }

    companion object {
        const val NAME = "poctos-test-keystore"
    }
}
