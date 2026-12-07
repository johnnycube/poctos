package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * "Every 30 s" on a machine whose parts failed. A network failure may heal, so the screen asks again. When every part
 * failed because every endpoint refused for the TLS version, asking again repeats it until the endpoint or the network
 * changes, so the screen stops asking; a refresh by hand still asks. Anything less keeps the polling: another endpoint
 * out of reach, such as a node that reboots behind a load balancer that ends TLS, may answer again soon.
 */
@OptIn(ExperimentalTestApi::class)
class AutoRefreshFailureUiTest {
    private val harness = Harness()
    private val route = Route.Machine(DemoTalos.homelab.id, "10.20.0.22", "talos-worker-2", controlPlane = false)

    private fun versionCalls() = harness.homelab.calls.count { it.first == TalosCall.VERSION }

    private fun ComposeUiTest.machineFailingWith(failure: TalosFailure, calls: List<TalosCall> = TalosCall.entries) {
        harness.homelab.failures.putAll(calls.associateWith { failure })
        val machine = MachineViewModel(route, harness.useCases, SavedStateHandle(), CoroutineScope(Dispatchers.Unconfined))
        mainClock.autoAdvance = false
        setContent {
            PoctosTheme {
                val state by machine.state.collectAsState()
                MachineScreen(state, machine::onIntent)
            }
        }
        waitForIdle()
        assertEquals(1, versionCalls())
        onNodeWithContentDescription(TOGGLE).performClick()
        mainClock.advanceTimeBy(AutoRefreshPeriod.inWholeMilliseconds + FRAMES)
        waitForIdle()
    }

    @Test
    fun aMachineOutOfReachIsAskedAgain() = runDesktopComposeUiTest(width = 400, height = 860) {
        machineFailingWith(TalosFailure.Unreachable("connection refused"))
        assertEquals(2, versionCalls())
    }

    @Test
    fun aMachineBehindAnEndpointWithoutTls13IsNotAskedAgain() = runDesktopComposeUiTest(width = 400, height = 860) {
        machineFailingWith(TLS_ON_EVERY_ENDPOINT)
        mainClock.advanceTimeBy(2 * AutoRefreshPeriod.inWholeMilliseconds)
        waitForIdle()
        assertEquals(1, versionCalls(), "no poll")

        onNodeWithContentDescription(REFRESH).performClick()
        waitForIdle()
        assertEquals(2, versionCalls(), "a refresh by hand")
    }

    /** The node behind the other endpoint reboots: its failure is suppressed behind the TLS version, and it comes back. */
    @Test
    fun aMachineWithAnotherEndpointOutOfReachIsAskedAgain() = runDesktopComposeUiTest(width = 400, height = 860) {
        machineFailingWith(TalosFailure.TlsVersionUnsupported(everyEndpoint = false, "10.20.0.11:50000 does not speak TLS 1.3"))
        assertEquals(2, versionCalls())
    }

    /** One part whose call met the TLS 1.2 endpoint after a blip of the other, while the rest answered. */
    @Test
    fun aMachineWithOnePartRefusedIsAskedAgain() = runDesktopComposeUiTest(width = 400, height = 860) {
        machineFailingWith(TLS_ON_EVERY_ENDPOINT, calls = listOf(TalosCall.SERVICES))
        assertEquals(2, versionCalls())
    }

    private companion object {
        val TLS_ON_EVERY_ENDPOINT = TalosFailure.TlsVersionUnsupported(everyEndpoint = true, "10.20.0.11:50000 does not speak TLS 1.3")
        const val TOGGLE = "Refresh every 30 seconds while this screen is open"
        const val REFRESH = "Refresh"
        const val FRAMES = 100L
    }
}
