package io.github.johnnycube.poctos.data.db

import android.content.Context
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
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
}
