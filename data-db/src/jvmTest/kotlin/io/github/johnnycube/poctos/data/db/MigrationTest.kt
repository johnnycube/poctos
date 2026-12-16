package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ListSort
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.SameCluster
import io.github.johnnycube.poctos.domain.model.SortedList
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.util.Properties
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** Data written by earlier versions survives the migrations (schema 1 to 2 to 3 to 4); `verifyMigrations` checks the schema. */
class MigrationTest {
    @Test
    fun `a cluster of 0_5 stays and the action log starts empty and guarded`() = runTest {
        val dir = Files.createTempDirectory("poctos-migration").toFile()
        val file = File(dir, "v1.db")
        File("src/commonMain/sqldelight/databases/1.db").copyTo(file)
        val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}")
        try {
            driver.execute(
                null,
                "INSERT INTO cluster VALUES ('lab', 'lab', '10.0.0.1', '', '-----BEGIN CERTIFICATE-----x', '${"ab".repeat(32)}', " +
                    "'os:admin', NULL, 'ED25519', 0)",
                0,
            )
            PoctosDatabase.Schema.migrate(driver, 1, PoctosDatabase.Schema.version)
            val database = PoctosDatabase(driver)
            assertEquals("lab", SqlClusterRepository(database, EmptyCoroutineContext).find(ClusterId("lab"))?.name)
            val log = SqlActionLog(database, EmptyCoroutineContext)
            assertTrue(log.all().isEmpty())
            val started = ActionLogEntry(
                Instant.parse("2026-12-08T14:02:00Z"), "a1", ClusterId("lab"), "lab", listOf("os:admin"), "10.0.0.1", "cp-1",
                MachineActionKind.REBOOT, ActionOutcome.STARTED, null,
            )
            log.append(started)
            assertEquals(listOf(started), log.all())
            assertFailsWith<Exception> { driver.execute(null, "UPDATE action_log SET outcome = 'ACCEPTED'", 0) }
            assertFailsWith<Exception> { driver.execute(null, "DELETE FROM action_log", 0) }
            assertEquals(listOf(started), log.all())
        } finally {
            driver.close()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a cluster and its action log of 0_6 stay, and its list order starts at the default`() = runTest {
        val dir = Files.createTempDirectory("poctos-migration").toFile()
        val file = File(dir, "v2.db")
        File("src/commonMain/sqldelight/databases/2.db").copyTo(file)
        // As the app opens its database: with foreign keys on every connection, which the cascade needs.
        val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties().apply { setProperty("foreign_keys", "true") })
        try {
            driver.execute(
                null,
                "INSERT INTO cluster VALUES ('lab', 'lab', '10.0.0.1', '', '-----BEGIN CERTIFICATE-----x', '${"ab".repeat(32)}', " +
                    "'os:reader', NULL, 'ED25519', 0)",
                0,
            )
            driver.execute(
                null,
                "INSERT INTO action_log (at, attempt, cluster_id, cluster_name, roles, node, hostname, action, outcome, detail) " +
                    "VALUES (0, 'a1', 'lab', 'lab', 'os:admin', '10.0.0.1', 'cp-1', 'REBOOT', 'STARTED', NULL)",
                0,
            )
            PoctosDatabase.Schema.migrate(driver, 2, PoctosDatabase.Schema.version)
            val database = PoctosDatabase(driver)
            assertEquals("lab", SqlClusterRepository(database, EmptyCoroutineContext).find(ClusterId("lab"))?.name)
            assertEquals(1, SqlActionLog(database, EmptyCoroutineContext).all().size)
            val sorts = SqlListSortStore(database, EmptyCoroutineContext)
            assertNull(sorts.find(ClusterId("lab"), SortedList.MEMBERS))
            sorts.save(ClusterId("lab"), SortedList.MEMBERS, ListSort("STATUS", descending = false))
            assertEquals(ListSort("STATUS", false), sorts.find(ClusterId("lab"), SortedList.MEMBERS))
            SqlClusterRepository(database, EmptyCoroutineContext).remove(ClusterId("lab"))
            assertNull(sorts.find(ClusterId("lab"), SortedList.MEMBERS))
        } finally {
            driver.close()
            dir.deleteRecursively()
        }
    }

    /** P2-34: what 0.6.0 logged stays as it is, guarded, and still names its machine, by the registration that sent it. */
    @Test
    fun `the action log of schema 3 stays and new rows carry the CA`() = runTest {
        val dir = Files.createTempDirectory("poctos-migration").toFile()
        val file = File(dir, "v3.db")
        File("src/commonMain/sqldelight/databases/3.db").copyTo(file)
        val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}")
        try {
            driver.execute(
                null,
                "INSERT INTO action_log (at, attempt, cluster_id, cluster_name, roles, node, hostname, action, outcome, detail) " +
                    "VALUES (5, 'a1', 'lab', 'lab', 'os:admin', '10.0.0.1', 'cp-1', 'REBOOT', 'STARTED', NULL)",
                0,
            )
            PoctosDatabase.Schema.migrate(driver, 3, PoctosDatabase.Schema.version)
            val log = SqlActionLog(PoctosDatabase(driver), EmptyCoroutineContext)
            val old = log.all().single()
            assertNull(old.ca)
            val ca = CaFingerprint("ab".repeat(32))
            val machine = SameCluster(ca, setOf(ClusterId("lab"))).machine(listOf("10.0.0.1"), "cp-1")
            assertEquals(listOf(old), log.sentSince(machine, Instant.fromEpochSeconds(0)))
            val new = old.copy(attempt = "a2", cluster = ClusterId("imported-again"), ca = ca)
            log.append(new)
            assertEquals(listOf(old, new), log.sentSince(machine, Instant.fromEpochSeconds(0)))
            assertFailsWith<Exception> { log.append(new.copy(attempt = "a3", ca = CaFingerprint("ab"))) }
            assertFailsWith<Exception> { driver.execute(null, "UPDATE action_log SET ca_sha256 = NULL", 0) }
            assertFailsWith<Exception> { driver.execute(null, "DELETE FROM action_log", 0) }
        } finally {
            driver.close()
            dir.deleteRecursively()
        }
    }
}
