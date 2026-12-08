package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The demo's edge cluster plays a write out, so the progress view can be seen without a cluster. */
class DemoWritesTest {
    private val sessions = FakeClusterSessions(script = DemoTalos::script)
    private val session = sessions.session(DemoTalos.edge.id)
    private val node = "10.30.0.6"

    private suspend fun TestScope.followed(action: MachineAction): List<FollowState> {
        session.writes.onAccepted(MachineWrite(node, action))
        val follow = FollowMachineWrite(sessions, testScheduler.timeSource)
        return follow(DemoTalos.edge.id, node, follow.start(action.kind)).toList()
    }

    @Test
    fun aRebootLeavesIsAwayBootsAndIsBack() = runTest {
        val states = followed(MachineAction.Reboot)
        assertEquals(
            listOf(FollowStep.LEAVING, FollowStep.OUT_OF_REACH, FollowStep.BOOTING, FollowStep.BACK),
            states.map { it.step }.distinct(),
        )
        assertTrue(states.last().seenLeaving)
    }

    @Test
    fun aShutdownStaysOff() = runTest {
        assertEquals(FollowStep.OFF, followed(MachineAction.Shutdown).last().step)
    }

    @Test
    fun anUpgradeComesBackOnTheImagesRelease() = runTest {
        val last = followed(MachineAction.Upgrade("ghcr.io/siderolabs/installer:v1.15.0")).last()
        assertEquals(FollowStep.BACK, last.step)
        assertEquals("v1.15.0", (last.version as Outcome.Success).value.tag)
    }
}
