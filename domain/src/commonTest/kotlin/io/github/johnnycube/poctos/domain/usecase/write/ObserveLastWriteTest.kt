package io.github.johnnycube.poctos.domain.usecase.write

import app.cash.turbine.test
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.WriteResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Instant

class ObserveLastWriteTest {
    private val kit = WriteKit()
    private val at = Instant.parse("2026-12-08T14:02:00Z")

    private fun row(
        attempt: String,
        outcome: ActionOutcome,
        detail: String? = null,
        node: String = WriteKit.worker.node,
        hostname: String = WriteKit.worker.hostname,
    ) = ActionLogEntry(
        at, attempt, kit.cluster.id, "homelab", listOf("os:admin"), node, hostname, MachineActionKind.REBOOT, outcome, detail,
    )

    @Test
    fun aStartedRowWithoutItsOutcomeReadsAsUnknown() = runTest {
        ObserveLastWrite(kit.clusters, kit.log)(kit.cluster.id, WriteKit.worker).test {
            assertNull(awaitItem())
            kit.log.append(row("a1", ActionOutcome.STARTED))
            assertEquals(LastWrite("a1", at, MachineActionKind.REBOOT, ActionOutcome.UNKNOWN, LastWrite.NO_OUTCOME), awaitItem())
            kit.log.append(row("a1", ActionOutcome.ACCEPTED, "actor"))
            assertEquals(ActionOutcome.ACCEPTED, awaitItem()?.outcome)
            kit.log.append(row("a2", ActionOutcome.STARTED))
            assertEquals("a2", awaitItem()?.attempt)
        }
    }

    /** A write that was confirmed but not sent leaves the machine's last write, an unknown one too, standing. */
    @Test
    fun aWriteThatWasNotSentDoesNotHideAnUnknownOne() = runTest {
        kit.log.append(row("a1", ActionOutcome.STARTED))
        kit.log.append(row("a1", ActionOutcome.UNKNOWN, "TIMEOUT"))
        kit.log.append(row("a2", ActionOutcome.NOT_SENT, "WINDOW_CLOSED"))
        ObserveLastWrite(kit.clusters, kit.log)(kit.cluster.id, WriteKit.worker).test {
            assertEquals(LastWrite("a1", at, MachineActionKind.REBOOT, ActionOutcome.UNKNOWN, "TIMEOUT"), awaitItem())
        }
    }

    /**
     * The session can close between the started row and the send: such an attempt has both rows and left the machine alone,
     * so it is neither the last write nor the answer to an unknown outcome before it, for the screen, the plan and the send.
     */
    @Test
    fun anAttemptThatStartedAndWasNotSentHidesNothing() = runTest {
        val observe = ObserveLastWrite(kit.clusters, kit.log)
        fun notSent(attempt: String) = listOf(row(attempt, ActionOutcome.STARTED), row(attempt, ActionOutcome.NOT_SENT, "SESSION"))
        notSent("a0").forEach { kit.log.append(it) }
        assertNull(observe(kit.cluster.id, WriteKit.worker).first(), "nothing was sent yet")
        kit.log.append(row("a1", ActionOutcome.STARTED))
        kit.log.append(row("a1", ActionOutcome.UNKNOWN, "TIMEOUT"))
        notSent("a2").forEach { kit.log.append(it) }
        // A started row that landed after its outcome row says the same.
        notSent("a3").reversed().forEach { kit.log.append(it) }
        assertEquals(
            LastWrite("a1", at, MachineActionKind.REBOOT, ActionOutcome.UNKNOWN, "TIMEOUT"),
            observe(kit.cluster.id, WriteKit.worker).first(),
        )
        kit.openWindow()
        val plan = PlanMachineWrite(kit.clusters, kit.sessions, kit.window, kit.log, kit.seen, kit.time)
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
        assertEquals("a1", ready.previousUnknown?.attempt)
        suspend fun reboot(acknowledged: String?) =
            kit.send()(
                kit.cluster.id,
                WriteKit.worker,
                MachineAction.Reboot,
                typed(kit.cluster.id, WriteKit.worker, MachineAction.Reboot, acknowledgedUnknown = acknowledged),
            )
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), reboot(null))
        assertIs<WriteResult.Accepted>(reboot("a1"))
        assertEquals(ActionOutcome.ACCEPTED, observe(kit.cluster.id, WriteKit.worker).first()?.outcome)
    }

    @Test
    fun anotherMachinesWriteIsNotThisOnes() = runTest {
        kit.log.append(row("a1", ActionOutcome.UNKNOWN, "TIMEOUT", node = "10.20.0.22", hostname = "talos-worker-2"))
        ObserveLastWrite(kit.clusters, kit.log)(kit.cluster.id, WriteKit.worker).test {
            assertNull(awaitItem())
        }
    }

    /**
     * `h1` got a write nobody knows the end of; another machine, `h2`, got one at the address `h1` has now.
     * Nobody was asked about the first for the second, so the first is still asked for.
     */
    @Test
    fun anUnknownOutcomeIsNotHiddenByAWriteToTheMachineThatHadTheAddress() = runTest {
        val unknown = listOf(row("unknown", ActionOutcome.STARTED, node = "10.20.0.50", hostname = WriteKit.worker.hostname))
        val other = listOf(ActionOutcome.STARTED, ActionOutcome.REFUSED).map { row("other", it, hostname = "h2") }
        (unknown + other).forEach { kit.log.append(it) }
        ObserveLastWrite(kit.clusters, kit.log)(kit.cluster.id, WriteKit.worker).test {
            assertEquals("unknown", awaitItem()?.attempt)
        }
        kit.openWindow()
        val plan = PlanMachineWrite(kit.clusters, kit.sessions, kit.window, kit.log, kit.seen, kit.time)
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
        assertEquals("unknown", ready.previousUnknown?.attempt)
        suspend fun reboot(acknowledged: String?) =
            kit.send()(
                kit.cluster.id,
                WriteKit.worker,
                MachineAction.Reboot,
                typed(kit.cluster.id, WriteKit.worker, MachineAction.Reboot, acknowledgedUnknown = acknowledged),
            )
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), reboot(null))
        assertIs<WriteResult.Accepted>(reboot("unknown"))
        assertNull(LastWrite.unresolved(kit.log.all), "named once, and done")
    }

    /** What resolves an unknown outcome: a later write sent to its machine, by address or name. Nothing before it, and no other. */
    @Test
    fun onlyALaterWriteToTheSameMachineResolvesAnUnknownOutcome() {
        val unknown = row("u", ActionOutcome.STARTED, node = "1", hostname = "a")
        fun sent(node: String, hostname: String) = row("s", ActionOutcome.STARTED, node = node, hostname = hostname) to
            row("s", ActionOutcome.ACCEPTED, node = node, hostname = hostname)
        for ((node, hostname, resolves) in listOf(Triple("1", "b", true), Triple("2", "a", true), Triple("2", "b", false))) {
            val later = sent(node, hostname).toList()
            assertEquals(if (resolves) null else "u", LastWrite.unresolved(listOf(unknown) + later)?.attempt, "$node $hostname")
            assertEquals("u", LastWrite.unresolved(later + unknown)?.attempt, "before it")
        }
        assertEquals("s", LastWrite.ofMachine(sent("2", "b").toList())?.attempt)
        val nameless = row("u", ActionOutcome.STARTED, node = "1", hostname = "")
        assertEquals("u", LastWrite.unresolved(listOf(nameless) + sent("2", "").toList())?.attempt, "two rows without a name share none")
    }
}
