package io.github.johnnycube.poctos.feature.machines

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.TestTimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class AreaViewModelTest {
    private val harness = Harness()
    private val worker = Route.Machine(DemoTalos.homelab.id, "10.20.0.22", "talos-worker-2", controlPlane = false)

    private val stack = MutableStateFlow(DrillStack(Route.Members(DemoTalos.homelab.id)).push(worker))

    private fun TestScope.viewModel(area: MachineArea, savedState: SavedStateHandle = SavedStateHandle()): AreaViewModel {
        val route = Route.Area.of(worker, area)
        stack.value = stack.value.push(route)
        return AreaViewModel(route, harness.useCases, stack, savedState, CoroutineScope(UnconfinedTestDispatcher(testScheduler)), age)
    }

    /** The clock of the answers' age. */
    private val age = TestTimeSource()

    private fun AreaViewModel.age() = state.value.answeredAt?.elapsedNow()

    private fun calls() = harness.homelab.calls.map { it.first }

    @Test
    fun theDisksAreaAsksForTheDisksOfItsNodeOnly() = runTest {
        val state = viewModel(MachineArea.DISKS).state.value
        assertFalse(state.loading)
        val disks = assertIs<AreaContent.Disks>(state.content)
        assertEquals(listOf("nvme0n1", "sda"), disks.disks.getOrNull()?.items?.map { it.id })
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.DISKS to "10.20.0.22"), harness.homelab.calls)
    }

    @Test
    fun theNetworkAreaAsksForLinksAndAddresses() = runTest {
        val network = assertIs<AreaContent.Network>(viewModel(MachineArea.NETWORK).state.value.content)
        assertIs<Outcome.Success<*>>(network.links)
        assertIs<Outcome.Success<*>>(network.addresses)
        assertEquals(setOf(TalosCall.LINKS, TalosCall.ADDRESSES), calls().toSet())
    }

    @Test
    fun theMountsAreaAsksForTheMounts() = runTest {
        assertIs<AreaContent.Mounts>(viewModel(MachineArea.MOUNTS).state.value.content)
        assertEquals(listOf(TalosCall.MOUNTS), calls())
    }

    /** One of its two answers renews the age: the other part shows its failure, nothing old. */
    @Test
    fun theAgeIsThatOfTheLastAnswers() = runTest {
        val area = viewModel(MachineArea.NETWORK)
        assertEquals(Duration.ZERO, area.age())
        age += 8.hours
        harness.homelab.hold(TalosCall.ADDRESSES)
        area.onIntent(AreaIntent.Refresh)
        assertEquals(8.hours, area.age(), "the parts shown are still the old ones")
        harness.homelab.failures[TalosCall.ADDRESSES] = TalosFailure.Timeout
        harness.homelab.release()
        assertIs<Outcome.Failure>(assertIs<AreaContent.Network>(area.state.value.content).addresses)
        assertEquals(Duration.ZERO, area.age())
    }

    /** The last answer stays below the failure, or is cut off by the lock: it is as old as it is. */
    @Test
    fun aRefreshThatFailedOrWasCancelledKeepsTheAge() = runTest {
        val area = viewModel(MachineArea.NETWORK)
        age += 8.hours
        harness.sessions.failures[worker.cluster] = TalosFailure.UnknownCluster(worker.cluster)
        area.onIntent(AreaIntent.Refresh)
        assertNotNull(area.state.value.failure)
        assertEquals(8.hours, area.age())
        harness.sessions.failures.clear()
        harness.homelab.hold(TalosCall.LINKS)
        area.onIntent(AreaIntent.Refresh)
        harness.sessions.disposeAll()
        assertEquals(8.hours, area.age())
    }

    @Test
    fun anAreaWithoutAnAnswerHasNoAge() = runTest {
        val disks = viewModel(MachineArea.DISKS)
        harness.homelab.failures[TalosCall.DISKS] = TalosFailure.Timeout
        disks.onIntent(AreaIntent.Refresh)
        assertNull(disks.age(), "the failure took the place of the disks")
        assertNull(viewModel(MachineArea.DISKS).age())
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
        assertIs<Outcome.Success<*>>(network.links)
        assertIs<Outcome.Failure>(network.addresses)
    }

    /** A down port or a down link with an address is a warning; the tunnels every node keeps down are not. */
    @Test
    fun aDownLinkIsAWarningOnlyWhereItMatters() = runTest {
        val network = assertIs<AreaContent.Network>(viewModel(MachineArea.NETWORK).state.value.content)
        val states = network.links.getOrNull()!!.items.associate { it.link.id to it.state }
        assertEquals(HealthState.WARNING, states["eth1"])
        assertEquals(HealthState.SUSPENDED, states["tunl0"])
        assertEquals(HealthState.SUSPENDED, states["sit0"])
        assertEquals(HealthState.HEALTHY, states["eth0"])
    }

    /** A node with thousands of links costs the first 500 only, and the area says how many more there are. */
    @Test
    fun onlyTheFirstItemsAreKept() = runTest {
        val machine = harness.homelab.machines.getValue(worker.node)
        val links = (0 until 10_000).map { Fixtures.links().first().copy(id = "veth$it", kind = "veth") }
        harness.homelab.machines[worker.node] = machine.copy(links = links)
        val network = assertIs<AreaContent.Network>(viewModel(MachineArea.NETWORK).state.value.content)
        val shown = network.links.getOrNull()!!
        assertEquals(AREA_ITEMS_SHOWN, shown.items.size)
        assertEquals(10_000 - AREA_ITEMS_SHOWN, shown.notShown)
        assertEquals(shown.keys.size, shown.keys.toSet().size)
    }

    /** One address on two links, or a node that lists an item twice: every key of the lazy list is still its own. */
    @Test
    fun keysStayUniqueWhenTheNodeRepeatsAnItem() {
        val shown = Shown.of(listOf("a", "b", "a", "a"), { it })
        assertEquals(listOf("a", "b", "a#1", "a#2"), shown.keys)
        assertEquals(0, shown.notShown)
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

    /** A closed area asks nothing on an unlock; opened again, it loads what it missed. */
    @Test
    fun aClosedAreaDoesNotLoadOnAnUnlock() = runTest {
        viewModel(MachineArea.MOUNTS)
        val open = stack.value
        stack.value = DrillStack(Route.Members(DemoTalos.homelab.id))
        harness.sessions.renew()
        assertEquals(1, calls().count { it == TalosCall.MOUNTS })
        stack.value = open
        assertEquals(2, calls().count { it == TalosCall.MOUNTS })
    }

    /** A reopened area refreshes at once: its last answer shows as being refreshed, never as if it were current. */
    @Test
    fun aReopenedAreaRefreshesAtOnce() = runTest {
        val area = viewModel(MachineArea.DISKS)
        val open = stack.value
        stack.value = DrillStack(Route.Members(DemoTalos.homelab.id))
        assertEquals(1, calls().count { it == TalosCall.DISKS })
        harness.homelab.hold()
        stack.value = open
        assertTrue(area.state.value.refreshing)
        assertNotNull(area.state.value.content)
        harness.homelab.release()
        assertFalse(area.state.value.refreshing)
        assertEquals(2, calls().count { it == TalosCall.DISKS })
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

    /** The number a second key gets may be a key of the node's own. */
    @Test
    fun noTwoItemsShareAKeyWhateverTheNodeLists() {
        val keys = uniqueKeys(listOf("a", "a", "a#1", "a#1", "a")) { it }
        assertEquals(keys.size, keys.toSet().size, "$keys")
        assertEquals("a", keys.first())
    }
}
