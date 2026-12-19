package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * "Every 30 s" on nodes that do not answer, with the screens' own timer: a load that takes longer than the period still ends,
 * so the screen says what is wrong instead of keeping the answer from before. The calls and the timer run on one clock.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class SlowAnswersUiTest {
    private val harness = Harness()
    private val cluster = DemoTalos.homelab.id
    private val worker = Route.Machine(cluster, "10.20.0.22", "talos-worker-2", controlPlane = false)
    private val list = DrillStack(Route.Home).push(Route.Members(cluster))

    private fun ComposeUiTest.scope() = CoroutineScope(UnconfinedTestDispatcher(mainClock.scheduler))

    private fun ComposeUiTest.pass(time: Duration) {
        mainClock.advanceTimeBy(time.inWholeMilliseconds)
        waitForIdle()
    }

    private fun calls(call: TalosCall) = harness.homelab.calls.count { it.first == call }

    /** Three control planes run into the call timeout one after the other, which takes as long as the period. */
    @Test
    fun theMemberListAnswersThoughEveryControlPlaneIsSilent() = runDesktopComposeUiTest(width = 400, height = 860) {
        mainClock.autoAdvance = false
        val members = MembersViewModel(cluster, harness.useCases, RecordingNavigator(list), SavedStateHandle(), scope())
        setContent {
            val state by members.state.collectAsState()
            PoctosTheme { MembersScreen(state, members::onIntent) }
        }
        pass(1.seconds)
        assertTrue(members.state.value.etcdMembers?.second is Outcome.Success, "the answer from before the outage")
        val before = members.state.value.answers
        members.onIntent(MembersIntent.AutoRefresh(true))
        harness.homelab.latency = 1.seconds
        harness.homelab.silent[TalosCall.ETCD_MEMBERS] = 10.seconds
        pass(5.minutes)
        val state = members.state.value
        assertEquals(Outcome.Failure(TalosFailure.Timeout), state.etcdMembers?.second)
        assertTrue(state.answers >= before + 3, "the refreshes ended: ${state.answers}")
    }

    @Test
    fun aMachineAnswersThoughACallTakesLongerThanThePeriod() = runDesktopComposeUiTest(width = 400, height = 860) {
        mainClock.autoAdvance = false
        harness.homelab.silent[TalosCall.SERVICES] = 40.seconds
        val machine =
            MachineViewModel(worker, harness.useCases, RecordingNavigator(list.push(worker)), SavedStateHandle(), scope())
        machine.onIntent(MachineIntent.AutoRefresh(true))
        setContent {
            val state by machine.state.collectAsState()
            PoctosTheme { MachineScreen(state, machine::onIntent) }
        }
        pass(5.minutes)
        assertFalse(machine.state.value.loading)
        assertTrue(machine.state.value.answers >= 4, "the refreshes ended: ${machine.state.value.answers}")
    }

    /** What asks for a new load gets one at once: the poll alone waits. */
    @Test
    fun anAreaAnswersAndARefreshByHandAnUnlockAndAReturnStillStartAnew() = runDesktopComposeUiTest(width = 400, height = 860) {
        mainClock.autoAdvance = false
        harness.homelab.silent[TalosCall.DISKS] = 40.seconds
        val route = Route.Area.of(worker, MachineArea.DISKS)
        val navigator = RecordingNavigator(list.push(worker).push(route))
        val area = AreaViewModel(route, harness.useCases, navigator.stack, SavedStateHandle(), scope())
        area.onIntent(AreaIntent.AutoRefresh(true))
        setContent {
            val state by area.state.collectAsState()
            PoctosTheme { AreaScreen(state, area::onIntent) }
        }
        pass(35.seconds)
        assertEquals(1, calls(TalosCall.DISKS), "a poll does nothing while a load runs")
        area.onIntent(AreaIntent.Refresh)
        assertEquals(2, calls(TalosCall.DISKS), "by hand")
        harness.sessions.renew()
        assertEquals(3, calls(TalosCall.DISKS), "an unlock")
        navigator.back()
        navigator.drill(route)
        assertEquals(4, calls(TalosCall.DISKS), "a route opened again")
        pass(2.minutes)
        assertTrue(area.state.value.answers >= 2, "the refreshes ended: ${area.state.value.answers}")
    }
}
