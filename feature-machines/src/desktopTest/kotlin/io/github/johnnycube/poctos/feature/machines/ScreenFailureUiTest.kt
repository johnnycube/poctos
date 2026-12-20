package io.github.johnnycube.poctos.feature.machines

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test

/**
 * A failure that stands for the whole screen is shown whole: on a small phone at twice the font size the TLS version
 * sentence is taller than the screen, so the screen scrolls to its end and to Retry, never cutting it.
 */
class ScreenFailureUiTest {
    private val phone = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.LIGHT)
    private val failure = TalosFailure.TlsVersionUnsupported(everyEndpoint = true, "10.20.0.11:50000 does not speak TLS 1.3")

    @Test
    fun theMemberListScrollsToTheEndOfItsFailure() = ScreenshotMatrix.render(
        phone,
        height = 560,
        width = 320,
        fontScale = 2f,
        content = { MembersScreen(MembersState(loading = false, failure = failure), {}) },
    ) {
        onNodeWithText("Retry").performScrollTo().assertIsDisplayed()
    }

    /** The name missing from the certificate, with the names it has, is as long and shown whole the same way. */
    @Test
    fun theMemberListScrollsToTheEndOfANameMismatch() = ScreenshotMatrix.render(
        phone,
        height = 560,
        width = 320,
        fontScale = 2f,
        content = { MembersScreen(MachineSamples.membersNameMismatch, {}) },
    ) {
        onNodeWithText("Retry").performScrollTo().assertIsDisplayed()
    }

    /** A cluster stored with an endpoint that is no address opens its screen, which names the endpoint. */
    @Test
    fun theMemberListNamesAnEndpointThatIsNoAddress() = ScreenshotMatrix.render(
        phone,
        height = 560,
        width = 320,
        fontScale = 2f,
        content = { MembersScreen(MembersState(loading = false, failure = TalosFailure.InvalidEndpoint("cp..lab")), {}) },
    ) {
        onNodeWithText("The endpoint is “cp..lab”.", substring = true).assertExists()
        onNodeWithText("Retry").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theMachineScrollsToTheEndOfItsFailure() = ScreenshotMatrix.render(
        phone,
        height = 560,
        width = 320,
        fontScale = 2f,
        content = { MachineScreen(MachineSamples.failed.copy(failure = failure), {}) },
    ) {
        onNodeWithText("Retry").performScrollTo().assertIsDisplayed()
    }
}
