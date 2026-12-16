package io.github.johnnycube.poctos.domain.usecase.write

import app.cash.turbine.test
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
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

    /** Review L4: a write that was confirmed but not sent leaves the machine's last write, an unknown one too, standing. */
    @Test
    fun aWriteThatWasNotSentDoesNotHideAnUnknownOne() = runTest {
        kit.log.append(row("a1", ActionOutcome.STARTED))
        kit.log.append(row("a1", ActionOutcome.UNKNOWN, "TIMEOUT"))
        kit.log.append(row("a2", ActionOutcome.NOT_SENT, "WINDOW_CLOSED"))
        ObserveLastWrite(kit.clusters, kit.log)(kit.cluster.id, WriteKit.worker).test {
            assertEquals(LastWrite("a1", at, MachineActionKind.REBOOT, ActionOutcome.UNKNOWN, "TIMEOUT"), awaitItem())
        }
    }

    @Test
    fun anotherMachinesWriteIsNotThisOnes() = runTest {
        kit.log.append(row("a1", ActionOutcome.UNKNOWN, "TIMEOUT", node = "10.20.0.22", hostname = "talos-worker-2"))
        ObserveLastWrite(kit.clusters, kit.log)(kit.cluster.id, WriteKit.worker).test {
            assertNull(awaitItem())
        }
    }
}
