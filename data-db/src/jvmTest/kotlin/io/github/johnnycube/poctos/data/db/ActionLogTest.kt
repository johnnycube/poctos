package io.github.johnnycube.poctos.data.db

import app.cash.turbine.test
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Instant

class ActionLogTest {
    private val db = TestDatabase(EmptyCoroutineContext)
    private val log = SqlActionLog(db.database, EmptyCoroutineContext)
    private val lab = ClusterId("lab")

    private fun row(
        attempt: String = "a1",
        outcome: ActionOutcome = ActionOutcome.STARTED,
        node: String = "10.20.0.21",
        cluster: ClusterId = lab,
        action: MachineActionKind = MachineActionKind.REBOOT,
        detail: String? = null,
    ) = ActionLogEntry(
        at = Instant.parse("2026-12-08T14:02:03.123456789Z"),
        attempt = attempt,
        cluster = cluster,
        clusterName = "homelab",
        roles = listOf("os:admin"),
        node = node,
        hostname = "talos-worker-1",
        action = action,
        outcome = outcome,
        detail = detail,
    )

    @Test
    fun `every field survives a round trip`() = runTest {
        val rows = listOf(
            row(),
            row(outcome = ActionOutcome.ACCEPTED, detail = "a3f2c1"),
            row(attempt = "a2", action = MachineActionKind.SHUTDOWN),
            row(attempt = "a2", action = MachineActionKind.SHUTDOWN, outcome = ActionOutcome.UNKNOWN, detail = "TIMEOUT"),
        )
        rows.forEach { log.append(it) }
        assertEquals(rows, log.all())
    }

    @Test
    fun `the latest sent attempt on a machine is read with all its rows`() = runTest {
        log.observeLatestSent(lab, "10.20.0.21").test {
            assertEquals(emptyList(), awaitItem())
            log.append(row("a1"))
            assertEquals(listOf("a1" to ActionOutcome.STARTED), awaitItem().map { it.attempt to it.outcome })
            log.append(row("a1", ActionOutcome.ACCEPTED))
            assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.ACCEPTED), awaitItem().map { it.outcome })
            log.append(row("a2", node = "10.20.0.22"))
            assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.ACCEPTED), awaitItem().map { it.outcome })
            log.append(row("a3", ActionOutcome.NOT_SENT, cluster = ClusterId("edge")))
            assertEquals("a1", awaitItem().first().attempt)
            // Review L4: a write that was not sent left the machine alone and does not hide the one before.
            log.append(row("a4", ActionOutcome.NOT_SENT, detail = "WINDOW_CLOSED"))
            assertEquals(listOf("a1", "a1"), awaitItem().map { it.attempt })
            log.append(row("a5"))
            assertEquals(listOf("a5"), awaitItem().map { it.attempt })
        }
    }

    /** Review L-a: every attempt sent since a time, a later refused one not hiding an earlier accepted one. */
    @Test
    fun `every attempt sent since a time is read with its rows`() = runTest {
        val early = Instant.parse("2026-12-08T14:00:00Z")
        val at = Instant.parse("2026-12-08T14:02:03.123456789Z")
        log.append(row("a0").copy(at = early))
        log.append(row("a1"))
        log.append(row("a1", ActionOutcome.ACCEPTED))
        log.append(row("a2"))
        log.append(row("a2", ActionOutcome.REFUSED, detail = "PERMISSION_DENIED"))
        log.append(row("a3", ActionOutcome.NOT_SENT, detail = "WINDOW_CLOSED"))
        log.append(row("a4", node = "10.20.0.22"))
        log.append(row("a5", cluster = ClusterId("edge")))
        assertEquals(
            listOf("a1" to ActionOutcome.STARTED, "a1" to ActionOutcome.ACCEPTED, "a2" to ActionOutcome.STARTED, "a2" to ActionOutcome.REFUSED),
            log.sentSince(lab, "10.20.0.21", early).map { it.attempt to it.outcome },
        )
        assertEquals(emptyList(), log.sentSince(lab, "10.20.0.21", at))
    }

    /**
     * Q66: the upgrade is out, its rows are not. The schema of 0.6's migration still takes one, as a development build
     * before Q66 wrote it; the log leaves it out rather than read it as another action.
     */
    @Test
    fun `a row of the upgrade a development build wrote is left out`() = runTest {
        val columns = "at, attempt, cluster_id, cluster_name, roles, node, hostname, action, image, outcome, detail"
        db.exec("INSERT INTO action_log ($columns) VALUES (0, 'a0', 'lab', 'lab', '', '10.20.0.21', 'h', 'UPGRADE', 'img', 'STARTED', NULL)")
        assertEquals(emptyList(), log.all())
        log.append(row())
        assertEquals(listOf(row()), log.all())
        assertEquals(2, db.rows("action_log"))
    }

    @Test
    fun `rows cannot be changed or deleted`() = runTest {
        log.append(row())
        assertFailsWith<Exception> { db.exec("UPDATE action_log SET outcome = 'ACCEPTED'") }
        assertFailsWith<Exception> { db.exec("DELETE FROM action_log") }
        assertEquals(1, db.rows("action_log"))
    }

    @Test
    fun `the schema refuses an unknown action, an outcome it does not know and an image on a reboot`() = runTest {
        val columns = "at, attempt, cluster_id, cluster_name, roles, node, hostname, action, image, outcome, detail"
        db.exec("INSERT INTO action_log ($columns) VALUES (0, 'a', 'lab', 'lab', '', 'n', 'h', 'REBOOT', NULL, 'STARTED', NULL)")
        db.assertRejected("INSERT INTO action_log ($columns) VALUES (0, 'a', 'lab', 'lab', '', 'n', 'h', 'RESET', NULL, 'STARTED', NULL)")
        db.assertRejected("INSERT INTO action_log ($columns) VALUES (0, 'a', 'lab', 'lab', '', 'n', 'h', 'REBOOT', NULL, 'DONE', NULL)")
        db.assertRejected("INSERT INTO action_log ($columns) VALUES (0, 'a', 'lab', 'lab', '', 'n', 'h', 'REBOOT', 'img', 'STARTED', NULL)")
        db.assertRejected("INSERT INTO action_log ($columns) VALUES (0, 'a', 'lab', 'lab', '', 'n', 'h', 'UPGRADE', NULL, 'STARTED', NULL)")
        db.assertRejected("INSERT INTO action_log ($columns) VALUES (0, '', 'lab', 'lab', '', 'n', 'h', 'REBOOT', NULL, 'STARTED', NULL)")
    }

    @Test
    fun `the log outlives its cluster`() = runTest {
        val clusters = SqlClusterRepository(db.database, EmptyCoroutineContext)
        clusters.save(io.github.johnnycube.poctos.domain.testing.Fixtures.cluster(id = "lab"))
        log.append(row())
        clusters.remove(lab)
        assertEquals(1, db.rows("action_log"))
    }

    @Test
    fun `only the oldest rows beyond the retention are trimmed`() = runTest {
        repeat(SqlActionLog.RETENTION + 3) { log.append(row(attempt = "a$it")) }
        assertEquals(SqlActionLog.RETENTION.toLong(), db.rows("action_log"))
        assertEquals("a3", log.all().first().attempt)
    }
}
