package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * "Every 30 s" on a machine whose parts failed and on a member list that failed. A network failure may heal, so the
 * screen asks again. When everything failed because every endpoint refused for the TLS version or the node refused the
 * certificate, asking again repeats it until something changes, so the screen stops asking; a refresh by hand still
 * asks. Anything less keeps the polling: another endpoint out of reach, such as a node that reboots behind a load
 * balancer that ends TLS, may answer again soon.
 */
@OptIn(ExperimentalTestApi::class)
class AutoRefreshFailureUiTest {
    private val harness = Harness()
    private val route = Route.Machine(DemoTalos.homelab.id, "10.20.0.22", "talos-worker-2", controlPlane = false)

    private fun versionCalls() = harness.homelab.calls.count { it.first == TalosCall.VERSION }

    private fun ComposeUiTest.machineFailingWith(failure: TalosFailure, calls: List<TalosCall> = TalosCall.entries) {
        harness.homelab.failures.putAll(calls.associateWith { failure })
        val machine =
            MachineViewModel(
                route,
                harness.useCases,
                RecordingNavigator(DrillStack(Route.Home).push(route)),
                SavedStateHandle(),
                CoroutineScope(Dispatchers.Unconfined),
            )
        mainClock.autoAdvance = false
        setContent {
            PoctosTheme {
                val state by machine.state.collectAsState()
                MachineScreen(state, machine::onIntent)
            }
        }
        waitForIdle()
        assertEquals(1, versionCalls())
        onNodeWithContentDescription(TOGGLE, substring = true).performClick()
        mainClock.advanceTimeBy(AutoRefreshPeriod.inWholeMilliseconds + FRAMES)
        waitForIdle()
    }

    @Test
    fun aMachineOutOfReachIsAskedAgain() = runDesktopComposeUiTest(width = 400, height = 860) {
        machineFailingWith(TalosFailure.Unreachable("connection refused"))
        assertEquals(2, versionCalls())
        onNodeWithText(PAUSED).assertDoesNotExist()
        onNodeWithContentDescription(TOGGLE, substring = true).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }

    /** A pause is never silent: the toggle still says on, so the screen says that it waits for a refresh. */
    @Test
    fun aPausedMachineSaysSo() = runDesktopComposeUiTest(width = 400, height = 860) {
        machineFailingWith(TLS_ON_EVERY_ENDPOINT)
        onNodeWithText(PAUSED).assertExists()
        onNodeWithContentDescription(TOGGLE, substring = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Paused"))
    }

    /** One per load: after a node out of reach the endpoint is asked too, without a node. */
    private fun memberCalls() = harness.homelab.calls.count { it.first == TalosCall.MEMBERS && it.second != null }

    private fun ComposeUiTest.memberListFailingWith(failure: TalosFailure) {
        harness.homelab.failures[TalosCall.MEMBERS] = failure
        val cluster = DemoTalos.homelab.id
        val navigator = RecordingNavigator(DrillStack(Route.Home).push(Route.Members(cluster)))
        val members = MembersViewModel(cluster, harness.useCases, navigator, SavedStateHandle(), CoroutineScope(Dispatchers.Unconfined))
        mainClock.autoAdvance = false
        setContent {
            PoctosTheme {
                val state by members.state.collectAsState()
                MembersScreen(state, members::onIntent)
            }
        }
        waitForIdle()
        assertEquals(1, memberCalls())
        onNodeWithText(PAUSED).assertDoesNotExist()
        onNodeWithContentDescription(TOGGLE, substring = true).performClick()
        mainClock.advanceTimeBy(AutoRefreshPeriod.inWholeMilliseconds + FRAMES)
        waitForIdle()
    }

    /** A member list out of reach keeps asking, since a node that reboots comes back, and says nothing of a pause. */
    @Test
    fun aMemberListOutOfReachIsAskedAgain() = runDesktopComposeUiTest(width = 400, height = 860) {
        memberListFailingWith(TalosFailure.Unreachable("connection refused"))
        assertEquals(2, memberCalls())
        onNodeWithText(PAUSED).assertDoesNotExist()
    }

    /** A certificate the node refuses is refused on every call, so the list pauses and says so the same way. */
    @Test
    fun aMemberListWhoseCertificateIsRefusedPausesAndSaysSo() = runDesktopComposeUiTest(width = 400, height = 860) {
        memberListFailingWith(TalosFailure.Unauthenticated)
        assertEquals(1, memberCalls(), "no poll")
        onNodeWithText(PAUSED).assertExists()
        onNodeWithContentDescription(TOGGLE, substring = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Paused"))
        onNodeWithTag(MembersTags.REFRESH).performClick()
        waitForIdle()
        assertEquals(2, memberCalls(), "a refresh by hand")
    }

    /** Every endpoint refused for the TLS version pauses the list as it pauses a machine. */
    @Test
    fun aMemberListBehindAnEndpointWithoutTls13Pauses() = runDesktopComposeUiTest(width = 400, height = 860) {
        memberListFailingWith(TLS_ON_EVERY_ENDPOINT)
        assertEquals(1, memberCalls(), "no poll")
        onNodeWithText(PAUSED).assertExists()
    }

    /** A machine whose node refuses the certificate on every part pauses as well. */
    @Test
    fun aMachineWhoseCertificateIsRefusedIsNotAskedAgain() = runDesktopComposeUiTest(width = 400, height = 860) {
        machineFailingWith(TalosFailure.Unauthenticated)
        assertEquals(1, versionCalls(), "no poll")
        onNodeWithText(PAUSED).assertExists()
    }

    @Test
    fun aMachineBehindAnEndpointWithoutTls13IsNotAskedAgain() = runDesktopComposeUiTest(width = 400, height = 860) {
        machineFailingWith(TLS_ON_EVERY_ENDPOINT)
        mainClock.advanceTimeBy(2 * AutoRefreshPeriod.inWholeMilliseconds)
        waitForIdle()
        assertEquals(1, versionCalls(), "no poll")

        onNodeWithTag(MachineTags.REFRESH).performClick()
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
        const val TOGGLE = "every 30 seconds while this screen is open"
        const val PAUSED = "Every 30 s is paused until a refresh gets an answer."
        const val FRAMES = 100L
    }
}
