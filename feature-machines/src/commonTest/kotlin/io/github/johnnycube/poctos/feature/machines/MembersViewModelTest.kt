package io.github.johnnycube.poctos.feature.machines

import androidx.lifecycle.SavedStateHandle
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

    private fun TestScope.viewModel(
        id: io.github.johnnycube.poctos.domain.model.ClusterId = cluster,
        savedState: SavedStateHandle = SavedStateHandle(),
    ) = MembersViewModel(id, harness.useCases, navigator, savedState, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

    private fun MembersState.hostnames() = rows.map { it.member.hostname }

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

    @Test
    fun theDefaultSortIsTheRoleSoTheTableShowsTalosOrder() = runTest {
        val state = viewModel().state.value
        assertEquals(MemberSort(MemberColumn.ROLE, descending = false), state.sort)
        assertEquals(listOf("talos-cp-1", "talos-cp-2", "talos-cp-3", "talos-worker-1", "talos-worker-2"), state.hostnames())
    }

    /** A column sorts ascending first, the same column again turns it around, and ties keep Talos's order. */
    @Test
    fun aColumnSortsAndTheSameColumnTurnsItAround() = runTest {
        val members = viewModel()
        members.onIntent(MembersIntent.SortBy(MemberColumn.STATUS))
        // The worker with a warning needs attention first; the ready machines follow in their own order.
        assertEquals("talos-worker-2", members.state.value.hostnames().first())
        members.onIntent(MembersIntent.SortBy(MemberColumn.HOSTNAME))
        members.onIntent(MembersIntent.SortBy(MemberColumn.HOSTNAME))
        assertEquals(MemberSort(MemberColumn.HOSTNAME, descending = true), members.state.value.sort)
        assertEquals(listOf("talos-worker-2", "talos-worker-1", "talos-cp-3", "talos-cp-2", "talos-cp-1"), members.state.value.hostnames())
    }

    /** Rotation, resizing and process death: a new ViewModel on the same saved state sorts the same way. */
    @Test
    fun theSortSurvivesANewViewModelOnTheSameSavedState() = runTest {
        val savedState = SavedStateHandle()
        viewModel(savedState = savedState).onIntent(MembersIntent.SortBy(MemberColumn.ADDRESSES))
        viewModel(savedState = savedState).onIntent(MembersIntent.SortBy(MemberColumn.ADDRESSES))
        val again = viewModel(savedState = savedState).state.value
        assertEquals(MemberSort(MemberColumn.ADDRESSES, descending = true), again.sort)
        assertEquals("talos-worker-2", again.hostnames().first())
    }

    @Test
    fun numbersInNamesAndAddressesSortByTheirValue() {
        assertEquals(
            listOf("10.20.0.9", "10.20.0.11", "10.20.0.100"),
            listOf("10.20.0.100", "10.20.0.11", "10.20.0.9").sortedWith(NaturalOrder),
        )
        assertEquals(listOf("node-2", "node-10"), listOf("node-10", "node-2").sortedWith(NaturalOrder))
    }
}
