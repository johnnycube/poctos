package io.github.johnnycube.poctos.feature.clusters

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.KeyHost
import io.github.johnnycube.poctos.ui.keys.KeyPane
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.keys.rememberFocusMemory
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.focusedControl
import io.github.johnnycube.poctos.ui.testing.press
import io.github.johnnycube.poctos.ui.testing.walkByTab
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The import by keyboard alone, inside the shell's [KeyHost]. */
class AddClusterKeysUiTest {
    private var keys = ScreenKeys()
    private val intents = mutableListOf<AddClusterIntent>()

    @Composable
    private fun Import(state: AddClusterState) = KeyHost(keys) {
        KeyPane(0) { AddClusterScreen(state, intents::add, {}, {}, {}) }
    }

    private fun render(
        state: () -> AddClusterState,
        size: ScreenshotSize = ScreenshotSize.COMPACT,
        block: DesktopComposeUiTest.() -> Unit,
    ) {
        // New ones for each window, or the focus of the last one would be brought back.
        keys = ScreenKeys()
        ScreenshotMatrix.render(ScreenshotVariant(size, ScreenshotTheme.DARK), content = { Import(state()) }, block = block)
    }

    private val source = listOf(AddClusterTags.OPEN_FILE, AddClusterTags.PASTE, AddClusterTags.SCAN)

    @Test
    fun everyStepIsWalkedInReadingOrder() {
        val contexts = AddClusterSamples.contexts.contexts.filter { it.importable }.map { AddClusterTags.context(it.name) }
        for (size in ScreenshotSize.entries) {
            render({ AddClusterSamples.source }, size) { assertEquals(source, walkByTab(), "$size") }
            render({ AddClusterSamples.contexts }, size) {
                assertEquals(listOf(AddClusterTags.BACK) + contexts + AddClusterTags.REVIEW + "Start over", walkByTab(), "$size")
            }
            render({ AddClusterSamples.reviewReader }, size) {
                assertEquals(listOf(AddClusterTags.BACK, AddClusterTags.IMPORT), walkByTab(), "$size")
            }
        }
    }

    /** Esc goes back one step, as Android's back; on the first step the shell's Esc leaves. */
    @Test
    fun escGoesBackOneStep() {
        var state by mutableStateOf(AddClusterSamples.reviewReader)
        render({ state }) {
            assertEquals(listOf(AppKey.BACK), keys.available)
            press(Key.Escape)
            assertEquals(listOf<AddClusterIntent>(AddClusterIntent.StepBack), intents)
            runOnIdle { state = AddClusterSamples.source }
            waitForIdle()
            assertEquals(emptyList(), keys.available)
        }
    }

    /** Its button is disabled while a source is read; a refused one leaves the user on the button they had pressed. */
    @Test
    fun aSourceThatFailsLeavesTheFocusOnItsButton() {
        listOf(AddClusterTags.OPEN_FILE, AddClusterTags.PASTE, AddClusterTags.SCAN).forEach { button ->
            var state by mutableStateOf(AddClusterSamples.source)
            render({ state }) {
                while (focusedControl() != button) press(Key.Tab)
                runOnIdle { state = state.copy(reading = true) }
                waitForIdle()
                assertEquals(null, focusedControl())
                runOnIdle { state = state.copy(reading = false, failure = TalosFailure.InvalidTalosconfig("line 1")) }
                waitForIdle()
                assertEquals(button, focusedControl())
            }
        }
    }

    /**
     * The command to copy can be selected, so it is a stop of its own, before the buttons, and one that semantics do not
     * know: the ring is all that says where the focus is.
     */
    @Test
    fun theSelectableCommandShowsItsRing() = render({ AddClusterSamples.source }) {
        val before = onRoot().captureToImage().toPixelMap().buffer
        press(Key.Tab)
        assertEquals(null, focusedControl())
        assertFalse(before.contentEquals(onRoot().captureToImage().toPixelMap().buffer), "no ring")
        press(Key.Tab)
        assertEquals(AddClusterTags.OPEN_FILE, focusedControl())
    }

    /** A new step starts at its top: no Enter pressed once more imports a key. */
    @Test
    fun aNewStepStartsAtItsTop() {
        var state by mutableStateOf(AddClusterSamples.reviewReader.copy(step = AddClusterStep.CONTEXTS))
        render({ state }) {
            while (focusedControl() != AddClusterTags.REVIEW) press(Key.Tab)
            press(Key.Enter)
            assertEquals(listOf<AddClusterIntent>(AddClusterIntent.Continue), intents)
            runOnIdle { state = AddClusterSamples.reviewReader }
            waitForIdle()
            press(Key.Enter)
            assertEquals(1, intents.size)
            // On the title: Tab goes on into the step, to the fingerprint that can be selected, and back to the arrow.
            press(Key.Tab)
            assertEquals(null, focusedControl())
            press(Key.Tab, shift = true)
            assertEquals(AddClusterTags.BACK, focusedControl())
        }
    }

    /** Before the import nothing of a talosconfig is saved, a context's name neither. */
    @Test
    fun noNameOfAContextIsSavedWithTheFocus() = runDesktopComposeUiTest(width = 411, height = 900) {
        val tester = RecreationTester(this)
        val names = AddClusterSamples.contexts.contexts.map { it.name }
        tester.setContent {
            val memory = rememberFocusMemory()
            PoctosTheme {
                KeyHost(remember(memory) { ScreenKeys(memory = memory) }, screens = listOf("import")) {
                    KeyPane(0, screen = "import") { AddClusterScreen(AddClusterSamples.contexts, {}, {}, {}, {}) }
                }
            }
        }
        val context = AddClusterTags.context(AddClusterSamples.contexts.contexts.first { it.importable }.name)
        while (focusedControl() != context) press(Key.Tab)
        val saved = tester.savedText()
        assertTrue("add-context-" in saved, "the place is not saved at all: $saved")
        names.forEach { assertFalse(it in saved, "$it: $saved") }
    }
}
