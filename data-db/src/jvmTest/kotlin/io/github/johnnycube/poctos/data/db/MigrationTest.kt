package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Instant

/** Data written by 0.5 survives the migration to 0.6 (schema version 1 to 2); `verifyMigrations` checks the schema. */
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
                MachineActionKind.REBOOT, null, ActionOutcome.STARTED, null,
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
}
