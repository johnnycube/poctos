package io.github.johnnycube.poctos.ui.keys

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The app's keys: which exist, which work at a moment, and where the focus is while screens and sheets come and go. */
@OptIn(InternalComposeUiApi::class)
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

    /** A sheet opened by a click has no focus in it. The first key starts there, not behind it, and shows its ring. */
    @Test
    fun theFirstKeyAfterAClickIsInTheSheet() {
        var open by mutableStateOf(false)
        host({
            Control("behind") { open = true }
            if (open) Overlay("Question", OverlayPlacement.DIALOG, onDismiss = { open = false }) { Control("yes") }
        }) {
            onNodeWithTag("behind").performMouseInput { click() }
            waitForIdle()
            repeat(2) { press(Key.Tab) }
            onNodeWithTag("behind").assertIsNotFocused()
            onNodeWithTag("yes").assertIsFocused()
        }
    }

    /** A sheet can open by itself while a key is down: letting go must not press what is there. */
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

    /** As [aKeyHeldWhenASheetOpensDoesNothingInIt], with the repeats a held key sends while it is down. */
    @Test
    fun theRepeatsOfAKeyHeldWhenASheetOpensDoNothingInIt() {
        var open by mutableStateOf(false)
        host({
            Control("a")
            if (open) {
                Overlay("Progress", OverlayPlacement.DIALOG, onDismiss = { done += "closed" }) { Control("close") { done += "pressed" } }
            }
        }) {
            press(Key.Tab)
            down(Key.Enter)
            runOnIdle { open = true }
            waitForIdle()
            repeat(2) { press(Key.Tab) }
            onNodeWithTag("close").assertIsFocused()
            repeat(3) { down(Key.Enter) }
            up(Key.Enter)
            waitForIdle()
            assertEquals(emptyList(), done)
            down(Key.Enter)
            up(Key.Enter)
            waitForIdle()
            assertEquals(listOf("pressed"), done)
        }
    }

    /** Review M2: the screens are still there for a frame after the lock, and their keys are not. */
    @Test
    fun theLockCountsBeforeTheScreensAreGone() {
        var unlocked = true
        var open by mutableStateOf(false)
        val locking = ScreenKeys(unlocked = { unlocked })
        runDesktopComposeUiTest(width = 800, height = 600) {
            setContent {
                PoctosTheme {
                    KeyHost(locking) {
                        val offered = mapOf(AppKey.REFRESH to { done += "refresh" }, AppKey.BACK to { done += "back" })
                        Column(Modifier.offersKeys(offered)) { Control("a") }
                        if (open) Overlay("Question", OverlayPlacement.DIALOG, onDismiss = { done += "closed" }) { Control("yes") }
                    }
                }
            }
            waitForIdle()
            assertEquals(listOf(AppKey.REFRESH, AppKey.BACK), locking.available)
            for (sheet in listOf(false, true)) {
                unlocked = true
                runOnIdle { open = sheet }
                waitForIdle()
                unlocked = false
                assertEquals(emptyList(), locking.available)
                ctrl(Key.R)
                press(Key.Escape)
                locking.closeOverlay()
                assertEquals(emptyList(), done)
            }
            unlocked = true
            press(Key.Escape)
            assertEquals(listOf("closed"), done)
        }
    }

    private fun ComposeUiTest.down(key: Key, ctrl: Boolean = false) {
        onRoot().performKeyPress(KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = ctrl))
    }

    private fun ComposeUiTest.up(key: Key, ctrl: Boolean = false) {
        onRoot().performKeyPress(KeyEvent(key, KeyEventType.KeyUp, isCtrlPressed = ctrl))
    }

    private class Window(focused: Boolean) : WindowInfo {
        override var isWindowFocused by mutableStateOf(focused)
    }

    /** Review L2: a key let go while another window had the focus never says so here. The next press is a new one. */
    @Test
    fun aKeyLetGoInAnotherWindowWorksAgain() {
        val window = Window(focused = true)
        var open by mutableStateOf(false)
        runDesktopComposeUiTest(width = 800, height = 600) {
            setContent {
                CompositionLocalProvider(LocalWindowInfo provides window) {
                    PoctosTheme {
                        KeyHost(keys) {
                            Column(Modifier.offersKeys(mapOf(AppKey.REFRESH to { done += "refresh" }))) { Control("a") }
                            if (open) Overlay("Question", OverlayPlacement.DIALOG, onDismiss = {}) { Control("yes") { done += "yes" } }
                        }
                    }
                }
            }
            waitForIdle()
            fun away() = listOf(false, true).forEach {
                runOnIdle { window.isWindowFocused = it }
                waitForIdle()
            }
            down(Key.R, ctrl = true)
            away()
            down(Key.R, ctrl = true)
            assertEquals(listOf("refresh", "refresh"), done)
            up(Key.R, ctrl = true)

            // The same for a key that was down when a sheet opened.
            done.clear()
            down(Key.Enter)
            runOnIdle { open = true }
            waitForIdle()
            repeat(2) { press(Key.Tab) }
            onNodeWithTag("yes").assertIsFocused()
            away()
            onNodeWithTag("yes").assertIsFocused()
            down(Key.Enter)
            up(Key.Enter)
            waitForIdle()
            assertEquals(listOf("yes"), done)
        }
    }

    /**
     * Review L3: after a rotation with two panes the list and the pane its row opened are composed again together. The
     * focus belongs to the pane opened last; the row gets it when the list comes back alone.
     */
    @Test
    fun theRowALeftPaneRemembersWaitsForThePaneBeside() = runDesktopComposeUiTest(width = 800, height = 600) {
        var beside by mutableStateOf(false)
        val tester = RecreationTester(this)
        tester.setContent {
            PoctosTheme {
                KeyHost(keys, screens = listOfNotNull("list", "machine".takeIf { beside })) {
                    Column {
                        KeyPane(0, screen = "list") {
                            val leaving = rememberLeaving()
                            Column {
                                listOf("first", "row").forEach { row ->
                                    TextButton(
                                        {
                                            leaving(row)
                                            beside = true
                                        },
                                        Modifier.focusPlace(row),
                                    ) { Text(row) }
                                }
                            }
                        }
                        if (beside) KeyPane(1, screen = "machine") { Control("machine") }
                    }
                }
            }
        }
        waitForIdle()
        repeat(2) { press(Key.Tab) }
        press(Key.Enter)
        waitForIdle()
        repeat(2) {
            tester.recreate()
            onNodeWithTag("row").assertIsNotFocused()
            press(Key.Tab)
            onNodeWithTag("machine").assertIsFocused()
        }
        runOnIdle { beside = false }
        tester.recreate()
        onNodeWithTag("row").assertIsFocused()
    }
}
