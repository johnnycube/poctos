package io.github.johnnycube.poctos.feature.machines

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.MachineArea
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.TestTimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class MachineViewModelTest {
    private val harness = Harness()
    private val controlPlane = Route.Machine(DemoTalos.homelab.id, "10.20.0.12", "talos-cp-2", controlPlane = true)
    private val worker = Route.Machine(DemoTalos.homelab.id, "10.20.0.22", "talos-worker-2", controlPlane = false)
    private val navigator = RecordingNavigator(DrillStack(Route.Members(DemoTalos.homelab.id)).push(worker))

    private fun TestScope.viewModel(route: Route.Machine, savedState: SavedStateHandle = SavedStateHandle()) =
        MachineViewModel(route, harness.useCases, navigator, savedState, CoroutineScope(UnconfinedTestDispatcher(testScheduler)), age)

    /** The clock of the answers' age. */
    private val age = TestTimeSource()

    private fun MachineViewModel.age() = state.value.answeredAt?.elapsedNow()

    private fun fail(node: String, vararg calls: TalosCall, with: TalosFailure = TalosFailure.Timeout) {
        harness.homelab.machines[node] = harness.homelab.machines.getValue(node).copy(failures = calls.associateWith { with })
    }

    @Test
    fun aControlPlaneNodeAlsoShowsEtcd() = runTest {
        val state = viewModel(controlPlane).state.value
        assertFalse(state.loading)
        val etcd = assertNotNull(state.detail?.etcd)
        assertEquals(3, assertIs<Outcome.Success<*>>(etcd.members).let { (it.value as List<*>).size })
        assertIs<Outcome.Success<*>>(etcd.status)
        assertEquals(setOf("10.20.0.12"), harness.homelab.calls.map { it.second }.toSet())
    }

    @Test
    fun aWorkerIsNeverAskedForEtcd() = runTest {
        val state = viewModel(worker).state.value
        assertNull(state.detail?.etcd)
        assertEquals(emptyList(), harness.homelab.calls.filter { it.first == TalosCall.ETCD_MEMBERS || it.first == TalosCall.ETCD_STATUS })
    }

    @Test
    fun aRefusedPartFailsAloneAndTheRestIsShown() = runTest {
        val machine = harness.homelab.machines.getValue("10.20.0.12")
        harness.homelab.machines["10.20.0.12"] = machine.copy(
            failures = mapOf(
                TalosCall.ETCD_STATUS to TalosFailure.PermissionDenied("not authorized"),
                TalosCall.MEMORY to TalosFailure.Timeout,
            ),
        )
        val detail = assertNotNull(viewModel(controlPlane).state.value.detail)
        assertEquals(Outcome.Failure(TalosFailure.PermissionDenied("not authorized")), detail.etcd?.status)
        assertEquals(Outcome.Failure(TalosFailure.Timeout), detail.memory)
        assertIs<Outcome.Success<*>>(detail.services)
        assertIs<Outcome.Success<*>>(detail.etcd?.members)
    }

    /** Every part is replaced at once, by its answer or its failure, so a part that failed leaves no old answer behind. */
    @Test
    fun theAgeIsThatOfTheLastAnswers() = runTest {
        val machine = viewModel(worker)
        assertEquals(Duration.ZERO, machine.age())
        age += 8.hours
        harness.homelab.hold(TalosCall.MEMORY)
        machine.onIntent(MachineIntent.Refresh)
        assertEquals(8.hours, machine.age(), "the parts shown are still the old ones")
        harness.homelab.release()
        assertEquals(Duration.ZERO, machine.age())
        age += 1.hours
        fail(worker.node, TalosCall.MEMORY)
        machine.onIntent(MachineIntent.Refresh)
        assertIs<Outcome.Failure>(machine.state.value.detail?.memory)
        assertEquals(Duration.ZERO, machine.age())
    }

    /** The parts stay below the failure, as old as they are; a lock in the middle of a refresh leaves them so too. */
    @Test
    fun aRefreshThatFailedOrWasCancelledKeepsTheAge() = runTest {
        val machine = viewModel(worker)
        age += 8.hours
        harness.sessions.failures[worker.cluster] = TalosFailure.UnknownCluster(worker.cluster)
        machine.onIntent(MachineIntent.Refresh)
        assertNotNull(machine.state.value.failure)
        assertEquals(8.hours, machine.age())
        harness.sessions.failures.clear()
        harness.homelab.hold(TalosCall.MEMORY)
        machine.onIntent(MachineIntent.Refresh)
        harness.sessions.disposeAll()
        assertEquals(8.hours, machine.age())
    }

    /** Nothing it said is on the screen: there is no age to tell. */
    @Test
    fun aMachineThatDoesNotAnswerHasNoAge() = runTest {
        val machine = viewModel(worker)
        fail(worker.node, *TalosCall.entries.toTypedArray())
        assertNull(viewModel(worker).age())
        machine.onIntent(MachineIntent.Refresh)
        assertNull(machine.age())
    }

    /** A locked app asks nothing and shows no failure for it: the screen waits, and the unlock loads it. */
    @Test
    fun whileLockedTheScreenWaitsAndTheUnlockLoadsIt() = runTest {
        harness.sessions.disposeAll()
        val machine = viewModel(worker)
        assertEquals(MachineState(worker), machine.state.value)
        assertTrue(harness.homelab.calls.isEmpty())
        harness.sessions.resume()
        assertNull(machine.state.value.failure)
        assertNotNull(machine.state.value.detail)
    }

    @Test
    fun aRefreshKeepsTheDetailWhileItRuns() = runTest {
        val machine = viewModel(worker)
        harness.homelab.latency = kotlin.time.Duration.parse("1s")
        machine.onIntent(MachineIntent.Refresh)
        assertEquals(true, machine.state.value.refreshing)
        assertNotNull(machine.state.value.detail)
        testScheduler.advanceUntilIdle()
        assertEquals(false, machine.state.value.refreshing)
    }

    @Test
    fun aLockCancelsEveryPartAndNothingItAnswersReachesTheState() = runTest {
        val machine = viewModel(controlPlane)
        val before = machine.state.value
        val session = harness.homelab.apply { hold() }
        machine.onIntent(MachineIntent.Refresh)
        assertEquals(7, session.inFlight)

        harness.sessions.disposeAll()
        assertEquals(7, session.cancelled.size)
        assertEquals(0, session.inFlightAtClose, "the calls ended before their session closed")
        assertEquals(before.detail, machine.state.value.detail)
        assertNull(machine.state.value.failure)
    }

    @Test
    fun afterTheUnlockNoFailureFlashesAndTheMachineLoadsAgain() = runTest {
        val machine = viewModel(worker)
        val seen = mutableListOf<MachineState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { machine.state.collect { seen += it } }
        harness.homelab.apply {
            hold()
            ignoresCancellation = true
        }
        machine.onIntent(MachineIntent.Refresh)
        harness.sessions.disposeAll()
        harness.sessions.resume()

        val detail = assertNotNull(machine.state.value.detail)
        val parts = listOf(detail.version, detail.status, detail.services, detail.memory, detail.load)
        assertTrue(parts.all { it is Outcome.Success })
        assertTrue(
            seen.none { state ->
                val detail = state.detail?.let { listOf(it.version, it.status, it.services, it.memory, it.load) }.orEmpty()
                state.failure != null || detail.any { it is Outcome.Failure }
            },
            "seen: $seen",
        )
        assertFalse(machine.state.value.refreshing)
    }

    /** As the member list's: the choice survives a new ViewModel on the same saved state, and is all that is saved. */
    @Test
    fun theAutoRefreshChoiceSurvivesANewViewModelAndNothingElseIsSaved() = runTest {
        val savedState = SavedStateHandle()
        assertFalse(viewModel(worker, savedState).state.value.autoRefresh)
        viewModel(worker, savedState).onIntent(MachineIntent.AutoRefresh(true))
        assertTrue(viewModel(worker, savedState).state.value.autoRefresh)
        assertEquals(setOf("machine.autoRefresh"), savedState.keys())
    }

    /** A log opens above its machine; another log of the same machine replaces it, and its row is marked while open. */
    @Test
    fun aServiceOrTheKernelLogOpensAboveTheMachineOneAtATime() = runTest {
        val machine = viewModel(worker)
        machine.onIntent(MachineIntent.OpenLog(LogSource.Service("kubelet")))
        val kubelet = Route.Logs.of(worker, LogSource.Service("kubelet"))
        assertEquals(kubelet, navigator.stack.value.top)
        assertEquals(LogSource.Service("kubelet"), machine.state.value.openLog)

        machine.onIntent(MachineIntent.OpenLog(LogSource.Kernel))
        val kernel = Route.Logs.of(worker, LogSource.Kernel)
        assertEquals(listOf(Route.Members(DemoTalos.homelab.id), worker, kernel), navigator.stack.value.routes)
        assertEquals(LogSource.Kernel, machine.state.value.openLog)

        navigator.back()
        assertNull(machine.state.value.openLog)
    }

    /** An area replaces a log above the machine and the other way round, so Back always returns to the machine. */
    @Test
    fun anAreaOpensAboveTheMachineAndReplacesALog() = runTest {
        val machine = viewModel(worker)
        machine.onIntent(MachineIntent.OpenLog(LogSource.Kernel))
        machine.onIntent(MachineIntent.OpenArea(MachineArea.DISKS))
        val disks = Route.Area.of(worker, MachineArea.DISKS)
        assertEquals(listOf(Route.Members(DemoTalos.homelab.id), worker, disks), navigator.stack.value.routes)
        assertEquals(MachineArea.DISKS, machine.state.value.openArea)
        assertNull(machine.state.value.openLog)

        machine.onIntent(MachineIntent.OpenArea(MachineArea.NETWORK))
        assertEquals(Route.Area.of(worker, MachineArea.NETWORK), navigator.stack.value.top)
        assertEquals(3, navigator.stack.value.routes.size)

        navigator.back()
        assertNull(machine.state.value.openArea)
    }

    /** The machine screen asks nothing of an area; only the area does, when it is open. */
    @Test
    fun theMachineAsksForNoArea() = runTest {
        viewModel(worker)
        val areaCalls = setOf(TalosCall.DISKS, TalosCall.LINKS, TalosCall.ADDRESSES, TalosCall.MOUNTS)
        assertTrue(harness.homelab.calls.none { it.first in areaCalls })
    }

    /** A certificate the node refuses is refused on every call, so "Every 30 s" pauses as for TLS on every endpoint. */
    @Test
    fun aMachineWhoseCertificateIsRefusedEverywherePausesAndOneRefusedPartDoesNot() = runTest {
        TalosCall.entries.forEach { harness.homelab.failures[it] = TalosFailure.Unauthenticated }
        val machine = viewModel(worker)
        machine.onIntent(MachineIntent.AutoRefresh(true))
        assertFalse(machine.state.value.polls)

        harness.homelab.failures.clear()
        harness.homelab.failures[TalosCall.SERVICES] = TalosFailure.Unauthenticated
        machine.onIntent(MachineIntent.Refresh)
        assertTrue(machine.state.value.polls)
    }
}
