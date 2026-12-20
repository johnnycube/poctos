package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The demo's garage cluster plays a write out, so the progress view can be seen without a cluster. */
class DemoWritesTest {
    private val sessions = FakeClusterSessions(script = DemoTalos::script)
    private val session = sessions.session(DemoTalos.garage.id)
    private val node = "10.30.0.6"

    private suspend fun TestScope.followed(action: MachineAction): List<FollowState> {
        session.writes.onAccepted(MachineWrite(node, action))
        val holds = MachineHolds(FakeActionLog(), TestTime(), testScheduler.timeSource)
        val follow = FollowMachineWrite(sessions, testScheduler.timeSource, SeenLeaving(), TestTime(), holds)
        return follow(DemoTalos.garage.id, node, follow.start(action.kind)).toList()
    }

    @Test
    fun aRebootLeavesIsAwayBootsAndIsBack() = runTest {
        val states = followed(MachineAction.Reboot)
        assertEquals(
            listOf(FollowStep.LEAVING, FollowStep.OUT_OF_REACH, FollowStep.BOOTING, FollowStep.SETTLING, FollowStep.BACK),
            states.map { it.step }.distinct(),
        )
        assertTrue(states.last().seenLeaving)
    }

    @Test
    fun aShutdownStaysOff() = runTest {
        assertEquals(FollowStep.OFF, followed(MachineAction.Shutdown).last().step)
    }
}
