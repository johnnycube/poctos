package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.SameCluster
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The demo's rows stay out of the database, and no question about a real machine misses the database because of the demo. */
class DemoActionLogTest {
    private val database = FakeActionLog()
    private val log = DemoActionLog(database)
    private val start = Instant.parse("2026-12-05T10:00:00Z")
    private val demoCa = DemoClusterRow.CA_FINGERPRINT
    private val realCa = CaFingerprint("ab".repeat(32))
    private val lab = ClusterId("lab")

    private fun entry(
        attempt: String,
        cluster: ClusterId,
        ca: CaFingerprint?,
        outcome: ActionOutcome = ActionOutcome.STARTED,
        second: Int = 0,
    ) =
        ActionLogEntry(
            at = start + second.seconds,
            attempt = attempt,
            cluster = cluster,
            clusterName = "x",
            roles = emptyList(),
            node = "192.0.2.21",
            hostname = "demo-worker-1",
            action = MachineActionKind.REBOOT,
            outcome = outcome,
            detail = null,
            ca = ca,
        )

    private fun machine(ca: CaFingerprint, registrations: Set<ClusterId>) =
        SameCluster(ca, registrations).machine(listOf("192.0.2.21"), "demo-worker-1")

    private suspend fun answers(ca: CaFingerprint, registrations: Set<ClusterId>): List<String> {
        val machine = machine(ca, registrations)
        val shown = log.observeSent(machine).first()
        assertEquals(shown, log.sentSince(machine, start - 1.seconds), "both questions have the same answer here")
        return shown.map { it.attempt }
    }

    @Test
    fun theDemosRowsStayInMemoryAndAllOthersGoToTheDatabase() = runTest {
        log.append(entry("demo-1", ClusterId.DEMO, demoCa))
        log.append(entry("lab-1", lab, realCa))
        // A real cluster that carries the demo's CA is a real cluster.
        log.append(entry("twin-1", lab, demoCa))
        assertEquals(listOf("lab-1", "twin-1"), database.all.map { it.attempt })
        assertEquals(listOf("demo-1"), answers(demoCa, setOf(ClusterId.DEMO)))
        assertEquals(listOf("lab-1"), answers(realCa, setOf(lab)))
    }

    /** A database that cannot be read makes every real write stop; the demo never asked it. */
    @Test
    fun onlyAQuestionAboutTheDemoAloneDoesWithoutTheDatabase() = runTest {
        log.append(entry("demo-1", ClusterId.DEMO, demoCa))
        database.unreadable = true
        assertEquals(listOf("demo-1"), answers(demoCa, setOf(ClusterId.DEMO)))
        for (doubtful in listOf(
            machine(realCa, setOf(lab)),
            machine(realCa, setOf(ClusterId.DEMO)),
            machine(demoCa, setOf(lab)),
            machine(demoCa, setOf(lab, ClusterId.DEMO)),
            machine(demoCa, setOf()),
        )) {
            assertFailsWith<IllegalStateException>("$doubtful") { log.sentSince(doubtful, start) }
            assertFailsWith<IllegalStateException>("$doubtful") { log.observeSent(doubtful).first() }
        }
    }

    /** Two registrations of what counts as one machine: what either of them sent holds it. */
    @Test
    fun aQuestionAboutBothGetsTheRowsOfBothInOrder() = runTest {
        log.append(entry("demo-1", ClusterId.DEMO, demoCa, second = 2))
        log.append(entry("twin-1", lab, demoCa, second = 1))
        log.append(entry("twin-1", lab, demoCa, ActionOutcome.ACCEPTED, second = 3))
        assertEquals(listOf("twin-1", "demo-1", "twin-1"), answers(demoCa, setOf(lab, ClusterId.DEMO)))
        assertEquals(listOf("twin-1", "twin-1"), answers(demoCa, setOf(lab)), "without the demo among them the demo says nothing")
    }

    /** The same two rules as the database's queries: what was sent, and all rows of its attempt. */
    @Test
    fun theDemosAnswersFollowTheDatabasesRules() = runTest {
        log.append(entry("not-sent", ClusterId.DEMO, demoCa, ActionOutcome.NOT_SENT))
        log.append(entry("sent", ClusterId.DEMO, demoCa))
        log.append(entry("sent", ClusterId.DEMO, demoCa, ActionOutcome.UNKNOWN, second = 5))
        val machine = machine(demoCa, setOf(ClusterId.DEMO))
        assertEquals(listOf("sent", "sent"), log.observeSent(machine).first().map { it.attempt })
        assertEquals(2, log.sentSince(machine, start + 4.seconds).size, "a late answer brings its start along")
        assertEquals(0, log.sentSince(machine, start + 5.seconds).size)
        assertEquals(0, log.observeSent(machine.copy(nodes = setOf("192.0.2.22"), hostname = "demo-worker-2")).first().size)
    }

    @Test
    fun theMemoryIsBounded() = runTest {
        repeat(600) { log.append(entry("demo-$it", ClusterId.DEMO, demoCa, second = it)) }
        val kept = answers(demoCa, setOf(ClusterId.DEMO))
        assertEquals(500, kept.size)
        assertEquals("demo-599", kept.last())
        assertTrue(database.all.isEmpty())
    }
}
