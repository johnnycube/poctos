package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.TalosCall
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class MachineViewModelTest {
    private val harness = Harness()
    private val controlPlane = Route.Machine(DemoTalos.homelab.id, "10.20.0.12", "talos-cp-2", controlPlane = true)
    private val worker = Route.Machine(DemoTalos.homelab.id, "10.20.0.22", "talos-worker-2", controlPlane = false)

    private fun TestScope.viewModel(route: Route.Machine) =
        MachineViewModel(route, harness.useCases, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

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

    @Test
    fun aLockedVaultFailsTheScreenAndTheUnlockLoadsAgain() = runTest {
        harness.sessions.disposeAll()
        val machine = viewModel(worker)
        assertEquals(TalosFailure.VaultLocked, machine.state.value.failure)
        DemoTalos.script(DemoTalos.homelab.id, harness.homelab)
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
}
