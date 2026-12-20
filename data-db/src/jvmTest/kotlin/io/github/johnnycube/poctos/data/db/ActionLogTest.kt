package io.github.johnnycube.poctos.data.db

import app.cash.turbine.test
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.SameCluster
import kotlinx.coroutines.flow.first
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
    private val labCa = CaFingerprint("ab".repeat(32))
    private val garageCa = CaFingerprint("cd".repeat(32))

    private fun row(
        attempt: String = "a1",
        outcome: ActionOutcome = ActionOutcome.STARTED,
        node: String = "10.20.0.21",
        cluster: ClusterId = lab,
        action: MachineActionKind = MachineActionKind.REBOOT,
        detail: String? = null,
        hostname: String = "talos-worker-1",
        ca: CaFingerprint? = labCa,
    ) = ActionLogEntry(
        at = Instant.parse("2026-12-08T14:02:03.123456789Z"),
        attempt = attempt,
        cluster = cluster,
        clusterName = "homelab",
        roles = listOf("os:admin"),
        node = node,
        hostname = hostname,
        action = action,
        outcome = outcome,
        detail = detail,
        ca = ca,
    )

    private fun machine(node: String = "10.20.0.21", hostname: String = "talos-worker-1", registrations: Set<ClusterId> = setOf(lab)) =
        SameCluster(labCa, registrations).machine(listOf(node), hostname)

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
    fun `every sent attempt on a machine is read with all its rows`() = runTest {
        log.observeSent(machine()).test {
            assertEquals(emptyList(), awaitItem())
            log.append(row("a1"))
            assertEquals(listOf("a1" to ActionOutcome.STARTED), awaitItem().map { it.attempt to it.outcome })
            log.append(row("a1", ActionOutcome.ACCEPTED))
            assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.ACCEPTED), awaitItem().map { it.outcome })
            log.append(row("a2", node = "10.20.0.22", hostname = "talos-worker-2"))
            assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.ACCEPTED), awaitItem().map { it.outcome })
            log.append(row("a3", ActionOutcome.NOT_SENT, cluster = ClusterId("garage"), ca = garageCa))
            assertEquals("a1", awaitItem().first().attempt)
            // A write that was not sent left the machine alone.
            log.append(row("a4", ActionOutcome.NOT_SENT, detail = "WINDOW_CLOSED"))
            assertEquals(listOf("a1", "a1"), awaitItem().map { it.attempt })
            log.append(row("a5"))
            assertEquals(listOf("a1", "a1", "a5"), awaitItem().map { it.attempt })
        }
    }

    /** Every attempt sent since a time, a later refused one not hiding an earlier accepted one. */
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
        log.append(row("a4", node = "10.20.0.22", hostname = "talos-worker-2"))
        log.append(row("a5", cluster = ClusterId("garage"), ca = garageCa))
        assertEquals(
            listOf(
                "a1" to ActionOutcome.STARTED,
                "a1" to ActionOutcome.ACCEPTED,
                "a2" to ActionOutcome.STARTED,
                "a2" to ActionOutcome.REFUSED,
            ),
            log.sentSince(machine(), early).map { it.attempt to it.outcome },
        )
        assertEquals(emptyList(), log.sentSince(machine(), at))
    }

    /** The answer came long after the start, as when the phone slept. The answer's time counts. */
    @Test
    fun `an attempt answered since a time is read however early it started`() = runTest {
        val early = Instant.parse("2026-12-08T14:00:00Z")
        log.append(row("a1").copy(at = early))
        log.append(row("a1", ActionOutcome.ACCEPTED))
        log.append(row("a2").copy(at = early))
        log.append(row("a2", ActionOutcome.NOT_SENT))
        assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.ACCEPTED), log.sentSince(machine(), early).map { it.outcome })
    }

    @Test
    fun `a CA that is no fingerprint is refused`() = runTest {
        for (ca in listOf("ab", "AB".repeat(32), "xy".repeat(32))) {
            assertFailsWith<Exception>(ca) { log.append(row(ca = CaFingerprint(ca))) }
        }
        assertEquals(emptyList(), log.all())
    }

    /** The SQL and [io.github.johnnycube.poctos.domain.model.SameMachine.isIn] name the same machine. */
    @Test
    fun `one machine is named by its cluster's CA and its address or hostname`() = runTest {
        val again = ClusterId("lab-again")
        val garage = ClusterId("garage")
        val rows = listOf(
            row("same"),
            row("again", cluster = again),
            row("removed", cluster = ClusterId("removed")),
            row("moved", node = "10.20.0.99"),
            row("renamed", hostname = "renamed"),
            row("neighbour", node = "10.20.0.22", hostname = "talos-worker-2"),
            row("garage", cluster = garage, ca = garageCa),
            row("another CA now", ca = garageCa),
            row("old", ca = null),
            row("old garage", cluster = garage, ca = null),
            row("nameless", node = "10.20.0.23", hostname = ""),
        )
        rows.forEach { log.append(it) }
        val early = Instant.parse("2026-12-08T14:00:00Z")
        val machines = listOf(machine(registrations = setOf(lab, again)), machine(hostname = ""), machine("10.20.0.50", ""))
        val expected = listOf(
            listOf("same", "again", "removed", "moved", "renamed", "old"),
            listOf("same", "again", "removed", "renamed", "old"),
            emptyList(),
        )
        for ((machine, attempts) in machines.zip(expected)) {
            assertEquals(attempts, log.sentSince(machine, early).map { it.attempt }, "$machine")
            assertEquals(attempts, rows.filter(machine::isIn).map { it.attempt }, "$machine")
            assertEquals(attempts, log.observeSent(machine).first().map { it.attempt }, "$machine")
        }
    }

    @Test
    fun `rows cannot be changed or deleted`() = runTest {
        log.append(row())
        assertFailsWith<Exception> { db.exec("UPDATE action_log SET outcome = 'ACCEPTED'") }
        assertFailsWith<Exception> { db.exec("DELETE FROM action_log") }
        assertEquals(1, db.rows("action_log"))
    }

    @Test
    fun `the schema refuses an unknown action, the upgrade and an outcome it does not know`() = runTest {
        val columns = "at, attempt, cluster_id, cluster_name, roles, node, hostname, action, outcome, detail"
        db.exec("INSERT INTO action_log ($columns) VALUES (0, 'a', 'lab', 'lab', '', 'n', 'h', 'REBOOT', 'STARTED', NULL)")
        db.assertRejected("INSERT INTO action_log ($columns) VALUES (0, 'a', 'lab', 'lab', '', 'n', 'h', 'RESET', 'STARTED', NULL)")
        db.assertRejected("INSERT INTO action_log ($columns) VALUES (0, 'a', 'lab', 'lab', '', 'n', 'h', 'REBOOT', 'DONE', NULL)")
        db.assertRejected("INSERT INTO action_log ($columns) VALUES (0, 'a', 'lab', 'lab', '', 'n', 'h', 'UPGRADE', 'STARTED', NULL)")
        db.assertRejected("INSERT INTO action_log ($columns) VALUES (0, '', 'lab', 'lab', '', 'n', 'h', 'REBOOT', 'STARTED', NULL)")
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
