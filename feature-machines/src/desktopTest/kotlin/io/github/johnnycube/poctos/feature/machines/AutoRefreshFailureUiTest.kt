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
 * "Every 30 s" on a machine whose every part failed. A network failure may heal, so the screen asks again; an endpoint
 * that does not speak TLS 1.3 refuses every call the same way until the talosconfig or the endpoint changes, so the
 * screen stops asking, and a refresh by hand still asks.
 */
@OptIn(ExperimentalTestApi::class)
class AutoRefreshFailureUiTest {
    private val harness = Harness()
    private val route = Route.Machine(DemoTalos.homelab.id, "10.20.0.22", "talos-worker-2", controlPlane = false)

    private fun versionCalls() = harness.homelab.calls.count { it.first == TalosCall.VERSION }

    private fun ComposeUiTest.machineFailingWith(failure: TalosFailure) {
        harness.homelab.failures.putAll(TalosCall.entries.associateWith { failure })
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
        machineFailingWith(TalosFailure.TlsVersionUnsupported(everyEndpoint = true, "10.20.0.11:50000 does not speak TLS 1.3"))
        mainClock.advanceTimeBy(2 * AutoRefreshPeriod.inWholeMilliseconds)
        waitForIdle()
        assertEquals(1, versionCalls(), "no poll")

        onNodeWithContentDescription(REFRESH).performClick()
        waitForIdle()
        assertEquals(2, versionCalls(), "a refresh by hand")
    }

    private companion object {
        const val TOGGLE = "Refresh every 30 seconds while this screen is open"
        const val REFRESH = "Refresh"
        const val FRAMES = 100L
    }
}
