package io.github.johnnycube.poctos.feature.machines

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.navigation.MachineArea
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
class AreaViewModelTest {
    private val harness = Harness()
    private val worker = Route.Machine(DemoTalos.homelab.id, "10.20.0.22", "talos-worker-2", controlPlane = false)

    private fun TestScope.viewModel(area: MachineArea, savedState: SavedStateHandle = SavedStateHandle()) =
        AreaViewModel(Route.Area.of(worker, area), harness.useCases, savedState, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

    private fun calls() = harness.homelab.calls.map { it.first }

    @Test
    fun theDisksAreaAsksForTheDisksOfItsNodeOnly() = runTest {
        val state = viewModel(MachineArea.DISKS).state.value
        assertFalse(state.loading)
        val disks = assertIs<AreaContent.Disks>(state.content)
        assertEquals(listOf("nvme0n1", "sda"), disks.disks.getOrNull()?.map { it.id })
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.DISKS to "10.20.0.22"), harness.homelab.calls)
    }

    @Test
    fun theNetworkAreaAsksForLinksAndAddresses() = runTest {
        val network = assertIs<AreaContent.Network>(viewModel(MachineArea.NETWORK).state.value.content)
        assertIs<Outcome.Success<*>>(network.detail.links)
        assertIs<Outcome.Success<*>>(network.detail.addresses)
        assertEquals(setOf(TalosCall.LINKS, TalosCall.ADDRESSES), calls().toSet())
    }

    @Test
    fun theMountsAreaAsksForTheMounts() = runTest {
        assertIs<AreaContent.Mounts>(viewModel(MachineArea.MOUNTS).state.value.content)
        assertEquals(listOf(TalosCall.MOUNTS), calls())
    }

    /** Older Talos has no such resource: the area says so in its place, calmly. */
    @Test
    fun aTypeTheNodeDoesNotHaveIsItsOwnFailure() = runTest {
        harness.homelab.failures[TalosCall.MOUNTS] = TalosFailure.UnknownResourceType("MountStatuses.block.talos.dev")
        val mounts = assertIs<AreaContent.Mounts>(viewModel(MachineArea.MOUNTS).state.value.content)
        assertEquals(TalosFailure.UnknownResourceType("MountStatuses.block.talos.dev"), (mounts.mounts as Outcome.Failure).failure)
    }

    @Test
    fun refusedAddressesLeaveTheLinksShown() = runTest {
        harness.homelab.failures[TalosCall.ADDRESSES] = TalosFailure.PermissionDenied("not authorized")
        val network = assertIs<AreaContent.Network>(viewModel(MachineArea.NETWORK).state.value.content)
        assertIs<Outcome.Success<*>>(network.detail.links)
        assertIs<Outcome.Failure>(network.detail.addresses)
    }

    @Test
    fun aLockCancelsTheLoadAndKeepsTheLastAnswer() = runTest {
        val area = viewModel(MachineArea.DISKS)
        val before = area.state.value.content
        val session = harness.homelab.apply { hold() }
        area.onIntent(AreaIntent.Refresh)
        assertEquals(1, session.inFlight)

        harness.sessions.disposeAll()
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.DISKS to "10.20.0.22"), session.cancelled)
        assertEquals(0, session.inFlightAtClose)
        assertEquals(before, area.state.value.content)
        assertNull(area.state.value.failure)
    }

    @Test
    fun anUnlockLoadsAgain() = runTest {
        viewModel(MachineArea.MOUNTS)
        harness.sessions.renew()
        assertEquals(2, calls().count { it == TalosCall.MOUNTS })
    }

    @Test
    fun resolvingAsksForLocalNetworkAccessAndLoadsAgain() = runTest {
        harness.network.permission = LocalNetworkPermission.NOT_ASKED
        val area = viewModel(MachineArea.DISKS)
        area.onIntent(AreaIntent.Resolve)
        assertEquals(1, harness.network.requests)
        assertEquals(2, calls().count { it == TalosCall.DISKS })
    }

    /** "Every 30 s" pauses only on what repeats until fixed, and only when every call of the area failed with it. */
    @Test
    fun everyThirtySecondsPausesOnlyOnWhatRepeatsUntilFixed() = runTest {
        val area = viewModel(MachineArea.NETWORK)
        area.onIntent(AreaIntent.AutoRefresh(true))
        assertTrue(area.state.value.polls)

        harness.homelab.failures[TalosCall.LINKS] = TalosFailure.Unauthenticated
        area.onIntent(AreaIntent.Refresh)
        assertTrue(area.state.value.polls, "the addresses answered")

        harness.homelab.failures[TalosCall.ADDRESSES] = TalosFailure.Unauthenticated
        area.onIntent(AreaIntent.Refresh)
        assertFalse(area.state.value.polls)
        assertTrue(area.state.value.autoRefreshPaused)

        harness.homelab.failures[TalosCall.ADDRESSES] = TalosFailure.Unreachable("no route to host")
        area.onIntent(AreaIntent.Refresh)
        assertTrue(area.state.value.polls)
    }

    @Test
    fun theChoiceOfEveryThirtySecondsSurvivesANewViewModel() = runTest {
        val savedState = SavedStateHandle()
        viewModel(MachineArea.DISKS, savedState).onIntent(AreaIntent.AutoRefresh(true))
        assertTrue(viewModel(MachineArea.DISKS, savedState).state.value.autoRefresh)
        assertEquals(setOf("area.autoRefresh"), savedState.keys())
    }
}
