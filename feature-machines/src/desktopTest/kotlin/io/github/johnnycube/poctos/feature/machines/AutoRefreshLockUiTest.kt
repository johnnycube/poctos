package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeClusterSession
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * "Every 30 s" and the app lock, the way the app composes them: the lock gate removes the screen while locked, and the
 * ViewModel outlives the lock. Polling stops with the lock and asks nothing behind it; after the unlock the screen
 * loads again and polls on, with the choice the user made before the lock.
 */
@OptIn(ExperimentalTestApi::class)
class AutoRefreshLockUiTest {
    private val harness = Harness()
    private val cluster = DemoTalos.homelab.id
    private val sessionsSeen = mutableSetOf<FakeClusterSession>()
    private var unlocked by mutableStateOf(true)

    private fun calls(call: TalosCall): Int {
        sessionsSeen += harness.homelab
        return sessionsSeen.sumOf { session -> session.calls.count { it.first == call } }
    }

    /** One period, and the frames that start the timer after a change. */
    private fun ComposeUiTest.onePeriod() = mainClock.advanceTimeBy(AutoRefreshPeriod.inWholeMilliseconds + FRAMES)

    private fun ComposeUiTest.lockAndUnlock(call: TalosCall) {
        onePeriod()
        waitForIdle()
        assertEquals(2, calls(call), "the first period asked again")

        unlocked = false
        runBlocking { harness.sessions.disposeAll() }
        mainClock.advanceTimeByFrame()
        waitForIdle()
        mainClock.advanceTimeBy(3 * AutoRefreshPeriod.inWholeMilliseconds)
        waitForIdle()
        assertEquals(2, calls(call), "nothing polls behind the lock")

        runBlocking { harness.sessions.resume() }
        unlocked = true
        mainClock.advanceTimeByFrame()
        waitForIdle()
        assertEquals(3, calls(call), "the unlock loads again")
        onNodeWithContentDescription(TOGGLE, substring = true).assertIsSelected()
        onePeriod()
        waitForIdle()
        assertEquals(4, calls(call), "and the polling goes on")
    }

    @Test
    fun theMemberListStopsPollingOnLockAndResumesAfterTheUnlock() = runDesktopComposeUiTest(width = 400, height = 860) {
        val navigator = RecordingNavigator(DrillStack(Route.Home).push(Route.Members(cluster)))
        val members = MembersViewModel(cluster, harness.useCases, navigator, SavedStateHandle(), CoroutineScope(Dispatchers.Unconfined))
        mainClock.autoAdvance = false
        setContent {
            PoctosTheme {
                if (unlocked) {
                    val state by members.state.collectAsState()
                    MembersScreen(state, members::onIntent)
                }
            }
        }
        waitForIdle()
        assertEquals(1, calls(TalosCall.MEMBERS))
        onNodeWithContentDescription(TOGGLE, substring = true).performClick()
        lockAndUnlock(TalosCall.MEMBERS)
    }

    @Test
    fun theMachineStopsPollingOnLockAndResumesAfterTheUnlock() = runDesktopComposeUiTest(width = 400, height = 860) {
        val route = Route.Machine(cluster, "10.20.0.22", "talos-worker-2", controlPlane = false)
        val machine =
            MachineViewModel(
                route,
                harness.useCases,
                RecordingNavigator(DrillStack(Route.Home).push(route)),
                SavedStateHandle(),
                CoroutineScope(Dispatchers.Unconfined),
            )
        mainClock.autoAdvance = false
        setContent {
            PoctosTheme {
                if (unlocked) {
                    val state by machine.state.collectAsState()
                    MachineScreen(state, machine::onIntent)
                }
            }
        }
        waitForIdle()
        assertEquals(1, calls(TalosCall.VERSION))
        onNodeWithContentDescription(TOGGLE, substring = true).performClick()
        lockAndUnlock(TalosCall.VERSION)
    }

    private companion object {
        const val TOGGLE = "every 30 seconds while this screen is open"
        const val FRAMES = 100L
    }
}
