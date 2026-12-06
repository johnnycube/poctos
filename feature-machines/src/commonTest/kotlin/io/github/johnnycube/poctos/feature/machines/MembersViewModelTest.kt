package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MembersViewModelTest {
    private val harness = Harness()
    private val cluster = DemoTalos.homelab.id
    private val membersRoute = Route.Members(cluster)
    private val navigator = RecordingNavigator(DrillStack(Route.Home).push(membersRoute))

    private fun TestScope.viewModel(id: io.github.johnnycube.poctos.domain.model.ClusterId = cluster) =
        MembersViewModel(id, harness.useCases, navigator, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

    @Test
    fun everyMachineIsListedControlPlaneFirstWithItsOwnStatus() = runTest {
        val state = viewModel().state.value
        assertFalse(state.loading)
        assertEquals(
            listOf("talos-cp-1", "talos-cp-2", "talos-cp-3", "talos-worker-1", "talos-worker-2"),
            state.rows.map { it.member.hostname },
        )
        val worker2 = state.rows.last().status
        assertIs<NodeStatus.Known>(worker2)
        assertEquals(HealthState.WARNING, worker2.verdict.state)
        assertTrue(state.rows.dropLast(1).all { (it.status as NodeStatus.Known).verdict.state == HealthState.HEALTHY })
        assertEquals(5, harness.homelab.calls.count { it.first == TalosCall.MACHINE_STATUS })
    }

    @Test
    fun aNodeThatDoesNotAnswerFailsOnlyItsOwnRow() = runTest {
        val machine = harness.homelab.machines.getValue("10.20.0.22")
        harness.homelab.machines["10.20.0.22"] =
            machine.copy(failures = mapOf(TalosCall.MACHINE_STATUS to TalosFailure.Unreachable("no route to host")))
        val state = viewModel().state.value
        assertNull(state.failure)
        assertEquals(TalosFailure.Unreachable("no route to host"), (state.rows.last().status as NodeStatus.Failed).failure)
        assertEquals(4, state.rows.count { it.status is NodeStatus.Known })
    }

    @Test
    fun aFailedMemberListIsShownNotHidden() = runTest {
        val state = viewModel(DemoTalos.offline.id).state.value
        assertFalse(state.loading)
        assertEquals(TalosFailure.Unreachable("connection refused"), state.failure)
        assertTrue(state.rows.isEmpty())
    }

    @Test
    fun aFailedRefreshKeepsTheListAndShowsTheFailureAbove() = runTest {
        val members = viewModel()
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Timeout
        members.onIntent(MembersIntent.Refresh)
        val state = members.state.value
        assertEquals(TalosFailure.Timeout, state.failure)
        assertEquals(5, state.rows.size)
        assertFalse(state.refreshing)
    }

    @Test
    fun openingAMachineDrillsAndOpeningAnotherReplacesIt() = runTest {
        val members = viewModel()
        val rows = members.state.value.rows
        members.onIntent(MembersIntent.Open(rows[0].member))
        members.onIntent(MembersIntent.Open(rows[3].member))
        assertEquals(
            listOf(
                "drill ${Route.Machine(cluster, "10.20.0.11", "talos-cp-1", controlPlane = true)}",
                "replace ${Route.Machine(cluster, "10.20.0.21", "talos-worker-1", controlPlane = false)}",
            ),
            navigator.moves,
        )
        assertEquals(
            listOf(Route.Home, membersRoute, Route.Machine(cluster, "10.20.0.21", "talos-worker-1", false)),
            navigator.stack.value.routes,
        )
        assertEquals("10.20.0.21", members.state.value.selectedNode)
    }

    @Test
    fun anUnlockOrAGrantLoadsAgain() = runTest {
        viewModel()
        val before = harness.homelab.calls.count { it.first == TalosCall.MEMBERS }
        harness.sessions.renew()
        assertEquals(before + 1, harness.homelab.calls.count { it.first == TalosCall.MEMBERS })
    }

    @Test
    fun resolvingAsksForLocalNetworkAccessAndLoadsAgain() = runTest {
        harness.network.permission = LocalNetworkPermission.NOT_ASKED
        val members = viewModel()
        val before = harness.homelab.calls.count { it.first == TalosCall.MEMBERS }
        members.onIntent(MembersIntent.Resolve)
        assertEquals(1, harness.network.requests)
        assertEquals(before + 1, harness.homelab.calls.count { it.first == TalosCall.MEMBERS })
    }
}
