package io.github.johnnycube.poctos.ui.keys

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test

/**
 * The one rule for the focus (spec, "Keys and pointer"): what opens gets it, Back returns it to the row one came from,
 * a rotation or another layout keeps it. The same for a keyboard and for a screen reader, whose window is in touch mode.
 */
@OptIn(ExperimentalTestApi::class)
class FocusMemoryTest {
    private var open by mutableStateOf(listOf("list"))
    private var table by mutableStateOf(false)

    /** Touch mode, as under a screen reader or a finger. */
    private object Touch : InputModeManager {
        override val inputMode: InputMode = InputMode.Touch

        override fun requestInputMode(inputMode: InputMode): Boolean = false
    }

    @Composable
    private fun App(reader: Boolean, touch: Boolean) {
        val modes = if (touch) Touch else LocalInputModeManager.current
        CompositionLocalProvider(LocalScreenReader provides reader, LocalInputModeManager provides modes) {
            val memory = rememberFocusMemory()
            val keys = remember(memory) { ScreenKeys(memory = memory) }
            PoctosTheme {
                KeyHost(keys, screens = open) {
                    if (open.last() == "list") KeyPane(0, screen = "list") { Rows() }
                    if (open.last() == "machine") {
                        KeyPane(1, screen = "machine") {
                            Column {
                                Text("Machine", Modifier.testTag("title").screenTitle())
                                TextButton({}, Modifier.focusPlace("refresh")) { Text("Refresh") }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Rows() {
        val leaving = rememberLeaving()
        val rows = @Composable {
            listOf("first", "second").forEach { row ->
                TextButton(
                    {
                        leaving(row)
                        open = listOf("list", "machine")
                    },
                    Modifier.focusPlace(row),
                ) { Text(row) }
            }
        }
        Column {
            Text("List", Modifier.testTag("title").screenTitle())
            // Another layout: the same rows in another place of the composition.
            if (table) Column { rows() } else rows()
        }
    }

    private fun app(reader: Boolean, touch: Boolean = reader, block: ComposeUiTest.(RecreationTester) -> Unit) =
        runDesktopComposeUiTest(width = 800, height = 600) {
            val tester = RecreationTester(this)
            tester.setContent { App(reader, touch) }
            waitForIdle()
            block(tester)
        }

    /** With a screen reader the focus waits until the reader knows the new controls. */
    private fun ComposeUiTest.settle() {
        waitForIdle()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
    }

    private fun ComposeUiTest.press(key: Key) = onRoot().performKeyInput { pressKey(key) }

    private fun ComposeUiTest.show(screens: List<String>) {
        runOnIdle { open = screens }
        settle()
    }

    private fun ComposeUiTest.opensAndReturns(tester: RecreationTester) {
        onNodeWithTag("title").assertIsFocused()
        tester.recreate()
        settle()
        onNodeWithTag("title").assertIsFocused()
        show(listOf("list"))
        onNodeWithTag("second").assertIsFocused()
        tester.recreate()
        settle()
        onNodeWithTag("second").assertIsFocused()
        runOnIdle { table = true }
        settle()
        onNodeWithTag("second").assertIsFocused()
    }

    @Test
    fun aKeyboardGoesInAndComesBack() = app(reader = false) { tester ->
        repeat(2) { press(Key.Tab) }
        onNodeWithTag("second").assertIsFocused()
        press(Key.Enter)
        settle()
        opensAndReturns(tester)
    }

    @Test
    fun aScreenReaderGoesInAndComesBack() = app(reader = true) { tester ->
        onNodeWithTag("second").performClick()
        settle()
        opensAndReturns(tester)
    }

    /** The title holds the focus but is no stop: the next Tab goes to the first control. */
    @Test
    fun theNextStepGoesIntoWhatOpened() = app(reader = false) {
        press(Key.Tab)
        press(Key.Enter)
        settle()
        press(Key.Tab)
        onNodeWithTag("refresh").assertIsFocused()
    }

    /** Who only touches the screen sees no ring and no keyboard come from it. */
    @Test
    fun aTouchMovesNothing() = app(reader = false, touch = true) {
        onNodeWithTag("second").performClick()
        settle()
        onNodeWithTag("title").assertIsNotFocused()
        show(listOf("list"))
        onNodeWithTag("second").assertIsNotFocused()
    }

    /** A machine opened again, from another row, starts at its title and not where the last visit ended. */
    @Test
    fun aScreenOpenedAnewStartsAtItsTitle() = app(reader = false) {
        press(Key.Tab)
        press(Key.Enter)
        settle()
        press(Key.Tab)
        onNodeWithTag("refresh").assertIsFocused()
        show(listOf("list"))
        onNodeWithTag("first").assertIsFocused()
        press(Key.Enter)
        settle()
        onNodeWithTag("title").assertIsFocused()
    }
}
