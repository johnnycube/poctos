package io.github.johnnycube.poctos.feature.machines

import androidx.compose.material3.Text
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A machine of which nothing answered says so once, with the way to ask again and what is still wanted: its log and its actions. */
@OptIn(ExperimentalTestApi::class)
class MachineDownUiTest {
    private val intents = mutableListOf<MachineIntent>()

    private fun shown(state: MachineState, width: Int = 400, block: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 900) {
        setContent { PoctosTheme { MachineScreen(state, intents::add, actions = { Text("the actions") }) } }
        waitForIdle()
        block()
    }

    private fun ComposeUiTest.count(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    /** A timeout here and a refused connection there are one outage. */
    @Test
    fun aMachineThatIsOffSaysItOnce() = listOf(400, 1100).forEach { width ->
        shown(MachineSamples.down, width) {
            assertEquals(1, count("The node did not answer in time.") + count("The node cannot be reached"), "$width")
            assertEquals(1, count("Retry"), "$width")
            onNodeWithTag(MachineTags.STATUS).assertDoesNotExist()
            onNodeWithTag(MachineTags.SERVICES).assertDoesNotExist()
            onNodeWithTag(MachineTags.AREAS).assertDoesNotExist()
            onNodeWithTag(MachineTags.KERNEL_LOG).assertIsDisplayed()
            onNodeWithText("the actions").performScrollTo().assertIsDisplayed()
            onNodeWithText("Retry").performClick()
            assertEquals(MachineIntent.Refresh, intents.last())
        }
    }

    @Test
    fun theSameRefusalOfEveryPartIsSaidOnceToo() = shown(MachineSamples.tlsVersionPaused) {
        assertEquals(1, count("does not speak TLS 1.3"))
    }

    /** One part that answered, or that failed in its own way, is worth its own place. */
    @Test
    fun aMachineThatAnswersAnythingKeepsItsParts() {
        val detail = MachineSamples.down.detail!!
        val answered = detail.copy(version = MachineSamples.controlPlane.detail!!.version)
        val refused = detail.copy(memory = Outcome.Failure(TalosFailure.PermissionDenied("not authorized")))
        listOf(answered, refused).forEach { mixed ->
            shown(MachineSamples.down.copy(detail = mixed)) {
                onNodeWithTag(MachineTags.DOWN).assertDoesNotExist()
                onNodeWithTag(MachineTags.STATUS).assertExists()
                onNodeWithTag(MachineTags.SERVICES).assertExists()
            }
        }
    }
}
