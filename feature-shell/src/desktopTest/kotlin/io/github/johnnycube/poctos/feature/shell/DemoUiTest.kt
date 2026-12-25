package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.ui.context.ContextTags
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The demo cluster in the shell: offered on an empty Home, said in words wherever it is shown, and removed with words of its own. */
@OptIn(ExperimentalTestApi::class)
class DemoUiTest {
    private val variants = ScreenshotSize.entries.map { ScreenshotVariant(it, ScreenshotTheme.DARK) }
    private val compact = variants.first()
    private val band = "Demo: made-up machines. Nothing is sent."

    private fun screen(
        state: ShellState,
        onIntent: (ShellIntent) -> Unit = {},
        variant: ScreenshotVariant = compact,
        block: ComposeUiTest.() -> Unit,
    ) = ScreenshotMatrix.render(variant, content = {
        ShellScreen(state, onIntent, routeContent = { Box(Modifier.fillMaxSize()) }, emptyDetail = {})
    }) { block() }

    @Test
    fun anEmptyHomeOffersTheDemoAfterAddCluster() {
        val intents = mutableListOf<ShellIntent>()
        screen(ShellSamples.empty, intents::add) {
            onNodeWithTag(HomeTags.DEMO).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            // By the keyboard: right after the way to add a cluster.
            var tabs = 0
            while (!focused(HomeTags.IMPORT) && tabs++ < 10) press(Key.Tab)
            onNodeWithTag(HomeTags.IMPORT).assertIsFocused()
            press(Key.Tab)
            onNodeWithTag(HomeTags.DEMO).assertIsFocused()
            press(Key.Enter)
        }
        assertEquals(listOf<ShellIntent>(ShellIntent.TryDemo), intents)
    }

    @Test
    fun aDemoThatCouldNotBeAddedIsSaidUnderItsAction() = screen(ShellSamples.empty.copy(demoFailed = true)) {
        onNodeWithTag(HomeTags.DEMO_FAILED).assertIsDisplayed().assertTextEquals("The demo cluster could not be added. Try again.")
    }

    /** One stop to read, and no live region: it does not change, so it interrupts nothing. */
    @Test
    fun theBandStandsAboveTheScreensOfTheDemoAlone() {
        for (variant in variants) {
            screen(ShellSamples.demoMembers, variant = variant) {
                onNodeWithTag(ShellTags.DEMO_BAND).assertIsDisplayed()
                onNodeWithText(band).assertIsDisplayed()
                assertNull(onNodeWithText(band).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion))
            }
            for (other in listOf(ShellSamples.members, ShellSamples.homeWithDemo, ShellSamples.empty)) {
                screen(other, variant = variant) { onNodeWithText(band).assertDoesNotExist() }
            }
        }
    }

    /** A short window has no height to give; the word in the chip or the rail stays. */
    @Test
    fun aShortWindowHasNoBandAndStillSaysDemo() {
        for ((size, window) in ScreenshotMatrix.SIDEWAYS) {
            val variant = ScreenshotVariant(size, ScreenshotTheme.DARK)
            ScreenshotMatrix.render(variant, height = window.second, width = window.first, fontScale = 2f, windowed = true, content = {
                ShellScreen(ShellSamples.demoMembers, {}, routeContent = { Box(Modifier.fillMaxSize()) }, emptyDetail = {})
            }) {
                onNodeWithText(band).assertDoesNotExist()
                val said = onNodeWithTag(ContextTags.railCluster("demo")).fetchSemanticsNode()
                    .config[SemanticsProperties.ContentDescription]
                assertTrue(said.single().startsWith("Demo cluster demo, "), "$said")
            }
        }
    }

    /** Under a question a screen reader does not walk on into the band. */
    @Test
    fun theBandIsSilentBehindAQuestion() = screen(ShellSamples.demoMembers.copy(confirmRemoval = ShellSamples.demo)) {
        onNodeWithText(band).assertDoesNotExist()
        onNodeWithTag(ShellTags.DEMO_BAND).assertExists()
    }

    @Test
    fun theRowOfTheDemoSaysSo() = screen(ShellSamples.homeWithDemo) {
        val texts = onNodeWithTag(HomeTags.cluster("demo")).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf("demo", "Demo"), texts.take(2))
        onNodeWithTag(HomeTags.cluster("homelab")).fetchSemanticsNode().config[SemanticsProperties.Text]
            .forEach { assertTrue("Demo" !in it.text) }
    }

    /** It has no certificate and no key, so its question does not speak of any. */
    @Test
    fun theDemoIsRemovedWithWordsOfItsOwn() {
        val intents = mutableListOf<ShellIntent>()
        screen(ShellSamples.demoRemoval, intents::add) {
            onNodeWithText("poctos removes the demo cluster from this phone. You can add it again at any time.").assertIsDisplayed()
            onNode(hasText("certificate and key", substring = true)).assertDoesNotExist()
            mainClock.advanceTimeBy(400)
            onNodeWithTag(HomeTags.CONFIRM_REMOVAL).performClick()
        }
        assertEquals(listOf<ShellIntent>(ShellIntent.ConfirmRemoval), intents)
        screen(ShellSamples.removal) { onNode(hasText("certificate and key", substring = true)).assertExists() }
    }

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.focused(tag: String): Boolean =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true
}
