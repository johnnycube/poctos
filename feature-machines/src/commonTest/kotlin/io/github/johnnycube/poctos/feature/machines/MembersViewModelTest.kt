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
import kotlinx.coroutines.launch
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
    fun aLockCancelsTheLoadAndNothingItAnswersReachesTheState() = runTest {
        val members = viewModel()
        val before = members.state.value
        val session = harness.homelab.apply { hold() }
        members.onIntent(MembersIntent.Refresh)
        assertEquals(1, session.inFlight)

        harness.sessions.disposeAll()
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.MEMBERS to "10.20.0.11"), session.cancelled)
        assertEquals(0, session.inFlightAtClose, "the call ended before its session closed")
        assertEquals(before.rows, members.state.value.rows)
        assertNull(members.state.value.failure, "the closed session's failure is not shown")
    }

    @Test
    fun aLockCancelsTheStatusesOfTheRowsToo() = runTest {
        val members = viewModel()
        val rows = members.state.value.rows
        val session = harness.homelab.apply { hold(TalosCall.MACHINE_STATUS) }
        members.onIntent(MembersIntent.Refresh)
        assertEquals(5, session.inFlight)

        harness.sessions.disposeAll()
        assertEquals(5, session.cancelled.size)
        assertEquals(0, session.inFlightAtClose)
        assertEquals(rows, members.state.value.rows, "every row keeps its last status")
    }

    @Test
    fun afterTheUnlockNoFailureFlashesAndTheListLoadsAgain() = runTest {
        val members = viewModel()
        val seen = mutableListOf<MembersState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { members.state.collect { seen += it } }
        // A gateway that cannot stop the call: it fails with the closed session's failure after the lock.
        harness.homelab.apply {
            hold()
            ignoresCancellation = true
        }
        members.onIntent(MembersIntent.Refresh)
        harness.sessions.disposeAll()
        harness.sessions.resume()

        val after = members.state.value
        assertTrue(seen.none { it.failure != null || it.rows.any { row -> row.status is NodeStatus.Failed } }, "seen: $seen")
        assertEquals(5, after.rows.size)
        assertFalse(after.refreshing)
        assertEquals(1, harness.homelab.calls.count { it.first == TalosCall.MEMBERS }, "the new session was asked again")
    }

    @Test
    fun whileLockedARefreshAsksNothing() = runTest {
        val members = viewModel()
        harness.sessions.disposeAll()
        val before = members.state.value
        members.onIntent(MembersIntent.Refresh)
        assertEquals(before, members.state.value)
        assertTrue(harness.homelab.calls.isEmpty())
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

    /** Q56: out of reach polls on; refused for the certificate or for TLS on every endpoint pauses. */
    @Test
    fun theListPausesOnlyOnWhatRepeatsUntilFixed() = runTest {
        val members = viewModel()
        members.onIntent(MembersIntent.AutoRefresh(true))
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Unreachable("connection refused")
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.polls)
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Timeout
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.polls)
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.TlsVersionUnsupported(everyEndpoint = false, "one endpoint")
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.polls)
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Unauthenticated
        members.onIntent(MembersIntent.Refresh)
        assertFalse(members.state.value.polls)
        assertTrue(members.state.value.autoRefreshPaused)
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.TlsVersionUnsupported(everyEndpoint = true, "every endpoint")
        members.onIntent(MembersIntent.Refresh)
        assertFalse(members.state.value.polls)
        harness.homelab.failures.remove(TalosCall.MEMBERS)
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.polls)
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

    /**
     * A recreation, a lock and process death all keep the choices of the screen: a new ViewModel on the same saved state
     * has them. The saved state holds those choices and nothing a cluster answered.
     */
    @Test
    fun theChoicesSurviveANewViewModelAndNothingElseIsSaved() = runTest {
        val savedState = SavedStateHandle()
        viewModel(savedState = savedState).apply {
            onIntent(MembersIntent.AutoRefresh(true))
            onIntent(MembersIntent.SortBy(MemberColumn.ADDRESSES))
        }
        val again = viewModel(savedState = savedState).state.value
        assertTrue(again.autoRefresh)
        assertEquals(MemberSort(MemberColumn.ADDRESSES), again.sort)
        assertEquals(setOf("members.sort.column", "members.sort.descending", "members.autoRefresh"), savedState.keys())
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
