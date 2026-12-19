package io.github.johnnycube.poctos.data.db

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.IdentitySummary
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.security.SecureRandom
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** What only a device can show about the SQLCipher wiring of the database (same as pock8s). */
@RunWith(AndroidJUnit4::class)
class SqlCipherDatabasesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val key = ByteArray(32).also(SecureRandom()::nextBytes)
    private val cluster = TalosCluster(
        id = ClusterId("lab"),
        name = "homelab",
        endpoints = listOf("192.168.10.11"),
        nodes = listOf("192.168.10.11"),
        caPem = "-----BEGIN CERTIFICATE-----\nTEST\n-----END CERTIFICATE-----\n",
        caFingerprint = CaFingerprint("ab".repeat(32)),
        identity = IdentitySummary(TalosRoles(setOf(TalosRole.READER)), null, KeyAlgorithm.ED25519),
        addedAt = Instant.parse("2026-12-05T10:00:00Z"),
    )

    @Before
    @After
    fun deleteDatabase() {
        SqlCipherDatabases.delete(context)
    }

    @Test
    fun theFileIsEncryptedAndLivesInNoBackupFilesDir() = runTest {
        val driver = SqlCipherDatabases.open(context, key)
        SqlClusterRepository(PoctosDatabase(driver), EmptyCoroutineContext).save(cluster)
        driver.close()

        val file = context.noBackupFilesDir.resolve(SqlCipherDatabases.FILE_NAME)
        assertTrue(file.exists(), "database in noBackupFilesDir")
        assertFalse(context.getDatabasePath(SqlCipherDatabases.FILE_NAME).exists(), "no copy in the backed-up databases directory")
        val header = file.readBytes()
        assertFalse(header.copyOfRange(0, 16).contentEquals("SQLite format 3\u0000".toByteArray()), "plaintext SQLite header")
        assertFalse(String(header, Charsets.ISO_8859_1).contains("lab.example.com"), "server name readable in the file")
    }

    @Test
    fun theRightKeyReadsTheDataAndAWrongKeyReadsNothing() = runTest {
        SqlCipherDatabases.open(context, key).use { driver ->
            SqlClusterRepository(PoctosDatabase(driver), EmptyCoroutineContext).save(cluster)
        }
        SqlCipherDatabases.open(context, key).use { driver ->
            assertEquals(cluster, SqlClusterRepository(PoctosDatabase(driver), EmptyCoroutineContext).find(cluster.id))
        }
        val wrong = ByteArray(32).also(SecureRandom()::nextBytes)
        SqlCipherDatabases.open(context, wrong).use { driver ->
            assertFailsWith<Exception> { SqlClusterRepository(PoctosDatabase(driver), EmptyCoroutineContext).find(cluster.id) }
        }
    }

    /** Through the step that opens it: a wrong key and damaged bytes are told, will not pass, and the file stays. */
    @Test
    fun aWrongKeyAndDamagedPagesAreToldAndTheFileStays() = runTest {
        SqlCipherDatabases.open(context, key).use { driver ->
            val clusters = SqlClusterRepository(PoctosDatabase(driver), EmptyCoroutineContext)
            repeat(100) { clusters.save(cluster.copy(id = ClusterId("lab-$it"), name = "homelab-$it")) }
        }
        val file = context.noBackupFilesDir.resolve(SqlCipherDatabases.FILE_NAME)
        // Whatever the log still holds is in the file after a clean close.
        val whole = file.readBytes()
        assertTrue(whole.size > 4 * PAGE, "${whole.size} bytes")

        assertLasts(ByteArray(32).also(SecureRandom()::nextBytes), "wrong key")
        assertContentEquals(whole, file.readBytes())
        assertNull(failure(key))

        // Each of them, so also those of the indexes, which no reading of a table touches.
        for (page in 0 until whole.size / PAGE) {
            val damaged = whole.clone().also { bytes -> for (i in 0 until 64) bytes[page * PAGE + 100 + i] = 0 }
            file.writeBytes(damaged)
            assertLasts(key, "page $page")
            assertContentEquals(damaged, file.readBytes(), "page $page")
        }
        SqlCipherDatabases.delete(context)
        assertFalse(SqlCipherDatabases.exists(context))
        assertNull(failure(key))
    }

    /** Opens it as the step after the unlock does, and returns why that failed. */
    private fun failure(key: ByteArray): Throwable? {
        val driver = LazySqlDriver { SqlCipherDatabases.open(context, key) }
        return try {
            driver.open()
            null
        } catch (e: Exception) {
            Log.i("poctos-db-test", "not opened", e)
            e
        } finally {
            driver.close()
        }
    }

    private fun assertLasts(key: ByteArray, what: String) =
        assertFalse(SqlCipherDatabases.mayPass(assertNotNull(failure(key), what)), what)

    @Test
    fun everyConnectionHasForeignKeysAndSecureDelete() {
        SqlCipherDatabases.open(context, key).use { driver ->
            assertEquals(1L, driver.pragma("foreign_keys"))
            assertEquals(1L, driver.pragma("secure_delete"))
        }
    }

    @Test
    fun theRawKeyIsTheBlobLiteralSqlCipherTakesWithoutKeyDerivation() {
        val raw = String(SqlCipherDatabases.rawKey(ByteArray(32) { it.toByte() }), Charsets.US_ASCII)
        assertEquals("x'000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f'", raw)
    }

    private fun SqlDriver.pragma(name: String): Long = executeQuery(
        identifier = null,
        sql = "PRAGMA $name",
        mapper = { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0)!! else -1L) },
        parameters = 0,
    ).value

    private companion object {
        const val PAGE = 4096
    }
}
