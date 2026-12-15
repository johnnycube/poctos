package io.github.johnnycube.poctos.ui.keys

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The app's keys: which exist, which work at a moment, and where the focus is while screens and sheets come and go. */
class KeysTest {
    private val keys = ScreenKeys()
    private val done = mutableListOf<String>()

    private fun host(content: @Composable () -> Unit, block: DesktopComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width = 800, height = 600) {
            setContent { PoctosTheme { KeyHost(keys) { content() } } }
            waitForIdle()
            block()
        }

    private fun ComposeUiTest.press(key: Key) = onRoot().performKeyInput { pressKey(key) }

    private fun ComposeUiTest.ctrl(key: Key) = onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(key) } }

    @Composable
    private fun Control(tag: String, onClick: () -> Unit = {}) = TextButton(onClick, Modifier.testTag(tag)) { Text(tag) }

    /** The whole list. A new key is a decision: none may start, confirm or shorten a write, or pass the lock (spec, "Keys"). */
    @Test
    fun theListIsThisOne() = assertEquals(
        listOf("FILTER", "REFRESH", "PREVIOUS_MACHINE", "NEXT_MACHINE") + (1..9).map { "CLUSTER_$it" } + "BACK",
        AppKey.entries.map { it.name },
    )

    @Test
    fun onlyWhatAScreenOffersWorks() = host({
        Column(Modifier.offersKeys(mapOf(AppKey.REFRESH to { done += "refresh" }))) { Control("a") }
    }) {
        assertEquals(listOf(AppKey.REFRESH), keys.available)
        press(Key.Slash)
        ctrl(Key.One)
        press(Key.R)
        ctrl(Key.R)
        assertEquals(listOf("refresh"), done)
    }

    /** A held key repeats its key down; it acts once. */
    @Test
    fun aHeldKeyActsOnce() = host({
        Column(Modifier.offersKeys(mapOf(AppKey.REFRESH to { done += "refresh" }))) { Control("a") }
    }) {
        onRoot().performKeyInput {
            keyDown(Key.CtrlLeft)
            keyDown(Key.R)
            advanceEventTime(3_000)
            keyUp(Key.R)
            keyUp(Key.CtrlLeft)
        }
        assertEquals(listOf("refresh"), done)
        ctrl(Key.R)
        assertEquals(listOf("refresh", "refresh"), done)
    }

    /** With two panes the focused one answers, else the one opened last; the arrows are the list's only with the focus in it. */
    @Test
    fun thePaneWithTheFocusAnswers() = host({
        Column {
            KeyPane(0) {
                Column(Modifier.offersKeys(mapOf(AppKey.REFRESH to { done += "list" }, AppKey.NEXT_MACHINE to null))) { Control("list") }
            }
            KeyPane(1) { Column(Modifier.offersKeys(mapOf(AppKey.REFRESH to { done += "machine" }))) { Control("machine") } }
        }
    }) {
        // At the start the focus waits at the pane opened last.
        ctrl(Key.R)
        press(Key.Tab)
        onNodeWithTag("machine").assertIsFocused()
        assertEquals(listOf(AppKey.REFRESH), keys.available)
        press(Key.Tab)
        onNodeWithTag("list").assertIsFocused()
        assertEquals(listOf(AppKey.REFRESH, AppKey.NEXT_MACHINE), keys.available)
        ctrl(Key.R)
        assertEquals(listOf("machine", "list"), done)
    }

    /** A control that goes away takes the focus with it: the keys still arrive, and Tab starts at the pane's beginning. */
    @Test
    fun theFocusNeverFallsToNothing() {
        var shown by mutableStateOf(true)
        host({
            Column {
                Control("rail")
                KeyPane(0) {
                    Column(Modifier.offersKeys(mapOf(AppKey.REFRESH to { done += "refresh" }))) {
                        Control("first")
                        if (shown) Control("gone")
                    }
                }
            }
        }) {
            repeat(2) { press(Key.Tab) }
            onNodeWithTag("gone").assertIsFocused()
            runOnIdle { shown = false }
            waitForIdle()
            ctrl(Key.R)
            assertEquals(listOf("refresh"), done)
            press(Key.Tab)
            onNodeWithTag("first").assertIsFocused()
        }
    }

    private fun withSheet(block: DesktopComposeUiTest.(() -> Boolean) -> Unit) {
        var open by mutableStateOf(false)
        host({
            val offered = mapOf(AppKey.REFRESH to "refresh", AppKey.CLUSTER_1 to "one", AppKey.BACK to "back")
            Column(Modifier.offersKeys(offered.mapValues { (_, name) -> { done += name } })) {
                Control("before")
                TextButton({ open = true }, Modifier.focusAfter(open).testTag("opener")) { Text("opener") }
                Control("after")
            }
            if (open) {
                Overlay("Question", OverlayPlacement.DIALOG, onDismiss = { open = false }) {
                    Control("yes") { done += "yes" }
                }
            }
        }) {
            repeat(2) { press(Key.Tab) }
            onNodeWithTag("opener").assertIsFocused()
            press(Key.Enter)
            waitForIdle()
            onNodeWithText("Question").assertExists()
            block { open }
        }
    }

    @Test
    fun whileASheetIsOpenOnlyEscActs() = withSheet { open ->
        assertEquals(listOf(AppKey.BACK), keys.available)
        ctrl(Key.R)
        ctrl(Key.One)
        // Nothing in it has the focus yet, so Enter answers nothing.
        press(Key.Enter)
        assertEquals(emptyList(), done)
        assertEquals(true, open())
        press(Key.Escape)
        assertEquals(false, open())
        assertEquals(emptyList(), done)
        waitForIdle()
        onNodeWithTag("opener").assertIsFocused()
        press(Key.Escape)
        assertEquals(listOf("back"), done)
    }

    /** Close, the button, and round again, both ways; never to what the sheet covers. */
    @Test
    fun tabGoesRoundInsideASheet() = withSheet {
        press(Key.Tab)
        onNodeWithTag("yes").assertIsNotFocused()
        press(Key.Tab)
        onNodeWithTag("yes").assertIsFocused()
        press(Key.Tab)
        waitForIdle()
        onNodeWithTag("yes").assertIsNotFocused()
        press(Key.Tab)
        onNodeWithTag("yes").assertIsFocused()
        repeat(2) {
            onRoot().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
            waitForIdle()
        }
        onNodeWithTag("yes").assertIsFocused()
        listOf("before", "opener", "after").forEach { onNodeWithTag(it).assertIsNotFocused() }
    }

    /** The Enter of a hold to confirm is still down when the next sheet opens: letting go must not press what is there. */
    @Test
    fun aKeyHeldWhenASheetOpensDoesNothingInIt() {
        var open by mutableStateOf(false)
        host({
            Control("a")
            if (open) {
                Overlay("Progress", OverlayPlacement.DIALOG, onDismiss = { done += "closed" }) { Control("close") { done += "pressed" } }
            }
        }) {
            press(Key.Tab)
            onRoot().performKeyInput { keyDown(Key.Enter) }
            runOnIdle { open = true }
            waitForIdle()
            repeat(2) { press(Key.Tab) }
            onNodeWithTag("close").assertIsFocused()
            onRoot().performKeyInput { keyUp(Key.Enter) }
            assertEquals(emptyList(), done)
            press(Key.Enter)
            assertEquals(listOf("pressed"), done)
        }
    }
}
