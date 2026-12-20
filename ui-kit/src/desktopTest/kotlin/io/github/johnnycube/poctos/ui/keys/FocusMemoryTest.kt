package io.github.johnnycube.poctos.ui.keys

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/**
 * The one rule for the focus (spec, "Keys and pointer"): what opens gets it, Back returns it to the row one came from,
 * a rotation or another layout keeps it. The same for a keyboard and for a screen reader, whose window is in touch mode.
 */
@OptIn(ExperimentalTestApi::class)
class FocusMemoryTest {
    private var open by mutableStateOf(listOf("list"))
    private var table by mutableStateOf(false)

    /** False while the lock has the window. */
    private var present by mutableStateOf(true)

    /** Touch mode, as under a screen reader or a finger. */
    private object Touch : InputModeManager {
        override val inputMode: InputMode = InputMode.Touch

        override fun requestInputMode(inputMode: InputMode): Boolean = false
    }

    /** As after a key. A click of a test is a touch. */
    private object Keyboard : InputModeManager {
        override val inputMode: InputMode = InputMode.Keyboard

        override fun requestInputMode(inputMode: InputMode): Boolean = true
    }

    @Composable
    private fun App(reader: Boolean, touch: Boolean) {
        val modes = if (touch) Touch else LocalInputModeManager.current
        CompositionLocalProvider(LocalScreenReader provides reader, LocalInputModeManager provides modes) {
            val memory = rememberFocusMemory()
            if (!present) return@CompositionLocalProvider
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

    /** How long after now [tag] gets the focus, in milliseconds of the app's clock; null if not within a second. */
    private fun ComposeUiTest.focusAfter(tag: String): Int? = (0..1_000 step 16).firstOrNull {
        mainClock.advanceTimeBy(16)
        runCatching { onNodeWithTag(tag).assertIsFocused() }.isSuccess
    }

    /** Android tells a screen reader only of controls it knew before: the wait holds on every way to a screen. */
    @Test
    fun theFocusWaitsForTheScreenReaderOnEveryWay() = app(reader = true) { tester ->
        mainClock.autoAdvance = false
        fun assertWaited(way: String, tag: String) {
            val after = focusAfter(tag)
            assertTrue(after != null && after >= 250, "$way: $after ms")
        }
        onNodeWithTag("second").performClick()
        assertWaited("opening", "title")
        open = listOf("list")
        assertWaited("Back", "second")
        // A lock removes the screens and an unlock brings them back, as a rotation does.
        present = false
        mainClock.advanceTimeBy(1_000)
        present = true
        assertWaited("unlock", "second")
        mainClock.autoAdvance = true
        tester.recreate()
        settle()
        onNodeWithTag("second").assertIsFocused()
    }

    /** A finger types in a field and turns the device: the new window has no on-screen keyboard at first. */
    @Test
    fun aFieldThatIsTypedIntoKeepsTheFocusThroughATurn() = runDesktopComposeUiTest(width = 800, height = 600) {
        val tester = RecreationTester(this)
        var keyboard by mutableStateOf(0)
        val clock = TestTimeSource()
        tester.setContent {
            CompositionLocalProvider(LocalInputModeManager provides Touch) {
                val memory = rememberFocusMemory()
                memory.clock = clock
                val keys = remember(memory) { ScreenKeys(memory = memory) }
                PoctosTheme {
                    FakeInsets(keyboard = keyboard) {
                        KeyHost(keys, screens = listOf("log")) {
                            KeyPane(0, screen = "log") { BasicTextField("x", {}, Modifier.focusPlace("filter", field = true)) }
                        }
                    }
                }
            }
        }
        onNodeWithTag("filter").performClick()
        keyboard = 300
        settle()
        tester.recreate { keyboard = 0 }
        settle()
        onNodeWithTag("filter").assertIsFocused()
        keyboard = 300
        settle()
        // One that closes sooner closed itself (`bringKeyboardBack`).
        repeat(5) { settle() }
        onNodeWithTag("filter").assertIsFocused()
        // Closed by the user: nothing is typed any more, and the next turn opens no keyboard.
        keyboard = 0
        settle()
        clock += 2.seconds
        tester.recreate()
        settle()
        onNodeWithTag("filter").assertIsNotFocused()
    }

    /** Two screens with a field each, for a finger; [keyboard] is the on-screen one, and [present] false while locked. */
    private fun fields(block: ComposeUiTest.(RecreationTester, keyboard: (Int) -> Unit) -> Unit) =
        runDesktopComposeUiTest(width = 800, height = 600) {
            val tester = RecreationTester(this)
            var keyboard by mutableStateOf(0)
            open = listOf("log")
            tester.setContent {
                CompositionLocalProvider(LocalInputModeManager provides Touch) {
                    val memory = rememberFocusMemory()
                    if (!present) return@CompositionLocalProvider
                    val screen = open.last()
                    PoctosTheme {
                        FakeInsets(keyboard = keyboard) {
                            KeyHost(remember(memory) { ScreenKeys(memory = memory) }, screens = open) {
                                key(screen) {
                                    KeyPane(0, screen = screen) {
                                        BasicTextField("x", {}, Modifier.focusPlace("$screen-field", field = true))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            onNodeWithTag("log-field").performClick()
            keyboard = 300
            settle()
            block(tester) { keyboard = it }
        }

    /** A lock takes the on-screen keyboard along; the unlocked screen starts without it. */
    @Test
    fun aFieldThatIsTypedIntoKeepsTheFocusThroughALock() = fields { _, keyboard ->
        present = false
        settle()
        keyboard(0)
        settle()
        present = true
        settle()
        onNodeWithTag("log-field").assertIsFocused()
    }

    /** The keyboard that was still due belonged to the screen that was left: the next one is not taken for typed into. */
    @Test
    fun aKeyboardThatNeverCameIsForgottenOnAnotherScreen() = fields { tester, keyboard ->
        tester.recreate { keyboard(0) }
        settle()
        onNodeWithTag("log-field").assertIsFocused()
        show(listOf("log", "other"))
        onNodeWithTag("other-field").performClick()
        settle()
        tester.recreate()
        settle()
        onNodeWithTag("other-field").assertIsNotFocused()
    }

    private class FakeKeyboard : SoftwareKeyboardController {
        var hidden = 0
        var shown = 0

        override fun show() {
            shown++
        }

        override fun hide() {
            hidden++
        }
    }

    /** [screen] with a memory above the lock, for a keyboard or a [reader] in touch mode. */
    private fun ComposeUiTest.locking(reader: Boolean, onScreen: () -> Int, controller: FakeKeyboard, screen: @Composable () -> Unit) {
        setContent {
            val modes = if (reader) Touch else Keyboard
            CompositionLocalProvider(
                LocalScreenReader provides reader,
                LocalInputModeManager provides modes,
                LocalSoftwareKeyboardController provides controller,
            ) {
                val memory = rememberFocusMemory()
                if (!present) return@CompositionLocalProvider
                PoctosTheme {
                    FakeInsets(keyboard = onScreen()) {
                        KeyHost(remember(memory) { ScreenKeys(memory = memory) }, screens = listOf("log")) {
                            KeyPane(0, screen = "log") { screen() }
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.lockAndUnlock(keyboard: (Int) -> Unit) {
        present = false
        settle()
        keyboard(0)
        settle()
        present = true
        settle()
    }

    /** The PIN is typed, which counts as a keyboard: the filter gets its focus back, and Compose would open the on-screen one. */
    @Test
    fun aFieldGetsItsFocusBackWithoutAKeyboardThatWasClosed() {
        for (reader in listOf(false, true)) {
            for (typing in listOf(false, true)) {
                runDesktopComposeUiTest(width = 800, height = 600) {
                    var keyboard by mutableStateOf(0)
                    val controller = FakeKeyboard()
                    locking(reader, { keyboard }, controller) { BasicTextField("x", {}, Modifier.focusPlace("filter", field = true)) }
                    onNodeWithTag("filter").performClick()
                    if (typing) keyboard = 300
                    settle()
                    controller.hidden = 0
                    lockAndUnlock { keyboard = it }
                    onNodeWithTag("filter").assertIsFocused()
                    assertEquals(!typing, controller.hidden > 0, "reader $reader, keyboard open before $typing")
                }
            }
        }
    }

    /**
     * The hostname typed into a sheet, as any field: the focus and the keyboard outlast a turn, and a second one right after. In
     * a `SaveableStateHolder`, as the shell shows every screen: it hands Android its own map, and writes into it again while the
     * old window goes, when the field has lost the focus.
     */
    @Test
    fun aFieldInASheetKeepsTheFocusAndTheKeyboardThroughATurn() {
        for (reader in listOf(false, true)) {
            for (typing in listOf(true, false)) {
                runDesktopComposeUiTest(width = 800, height = 600) {
                    val tester = RecreationTester(this)
                    var keyboard by mutableStateOf(0)
                    val controller = FakeKeyboard()
                    tester.setContent {
                        CompositionLocalProvider(
                            LocalScreenReader provides reader,
                            LocalInputModeManager provides Touch,
                            LocalSoftwareKeyboardController provides controller,
                        ) {
                            val memory = rememberFocusMemory()
                            PoctosTheme {
                                FakeInsets(keyboard = keyboard) {
                                    KeyHost(remember(memory) { ScreenKeys(memory = memory) }, screens = listOf("machine")) {
                                        KeyPane(0, screen = "machine") {}
                                        rememberSaveableStateHolder().SaveableStateProvider("machine") {
                                            Overlay("Reboot", OverlayPlacement.BOTTOM_SHEET, {}) {
                                                BasicTextField("talos", {}, Modifier.testTag("hostname").keepsFocusInSheet())
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    settle()
                    onNodeWithTag("hostname").performClick()
                    if (typing) keyboard = 300
                    settle()
                    onNodeWithTag("hostname").assertIsFocused()
                    repeat(2) { turn ->
                        val case = "reader $reader, keyboard open before $typing, turn $turn"
                        controller.hidden = 0
                        tester.recreate { keyboard = 0 }
                        settle()
                        assertEquals(true, onNodeWithTag("hostname").fetchSemanticsNode().config[SemanticsProperties.Focused], case)
                        assertEquals(!typing, controller.hidden > 0, case)
                        assertTrue("talos" !in tester.savedText(), case)
                    }
                }
            }
        }
    }

    /**
     * Held sideways the keyboard app closes itself after it opened in the new window, on a busy device seconds later and not only
     * once: it is asked for again. One that closes after that was closed by the user and stays closed, as does one that was closed
     * before the turn.
     */
    @Test
    fun aKeyboardThatClosesItselfAfterATurnIsAskedForAgain() {
        val cases = listOf(
            Triple(true, listOf(300L), true),
            Triple(true, listOf(3_000L), true),
            Triple(true, listOf(6_000L), false),
            Triple(true, listOf(300L, 2_000L), true),
            Triple(true, listOf(4_000L, 1_000L), true),
            Triple(true, listOf(4_000L, 2_000L), false),
            Triple(false, emptyList(), false),
        )
        for ((typing, openFor, asked) in cases) {
            runDesktopComposeUiTest(width = 800, height = 600) {
                val tester = RecreationTester(this)
                var keyboard by mutableStateOf(0)
                val controller = FakeKeyboard()
                val clock = TestTimeSource()
                tester.setContent {
                    CompositionLocalProvider(
                        LocalInputModeManager provides Touch,
                        LocalSoftwareKeyboardController provides controller,
                    ) {
                        val memory = rememberFocusMemory()
                        memory.clock = clock
                        PoctosTheme {
                            FakeInsets(keyboard = keyboard) {
                                KeyHost(remember(memory) { ScreenKeys(memory = memory) }, screens = listOf("machine")) {
                                    Overlay("Reboot", OverlayPlacement.BOTTOM_SHEET, {}) {
                                        BasicTextField("", {}, Modifier.testTag("hostname").keepsFocusInSheet())
                                    }
                                }
                            }
                        }
                    }
                }
                settle()
                onNodeWithTag("hostname").performClick()
                if (typing) keyboard = 300
                settle()
                tester.recreate { keyboard = 0 }
                mainClock.advanceTimeBy(200)
                openFor.forEach { millis ->
                    keyboard = 300
                    waitForIdle()
                    mainClock.advanceTimeBy(millis)
                    clock += millis.milliseconds
                    controller.shown = 0
                    keyboard = 0
                    waitForIdle()
                    // Asked for at 500 ms.
                    mainClock.advanceTimeBy(700)
                    clock += 700.milliseconds
                    waitForIdle()
                }
                assertEquals(asked, controller.shown > 0, "typing $typing, open for $openFor ms")
                onNodeWithTag("hostname").assertIsFocused()
            }
        }
    }

    /** The user left the field for another control of the sheet: a turn does not bring the focus back to the field. */
    @Test
    fun aFieldInASheetThatWasLeftGetsNoFocusBack() = runDesktopComposeUiTest(width = 800, height = 600) {
        val tester = RecreationTester(this)
        tester.setContent {
            CompositionLocalProvider(LocalInputModeManager provides Touch) {
                val memory = rememberFocusMemory()
                PoctosTheme {
                    KeyHost(remember(memory) { ScreenKeys(memory = memory) }, screens = listOf("machine")) {
                        rememberSaveableStateHolder().SaveableStateProvider("machine") {
                            Overlay("Reboot", OverlayPlacement.BOTTOM_SHEET, {}) {
                                BasicTextField("", {}, Modifier.testTag("hostname").keepsFocusInSheet())
                                BasicTextField("", {}, Modifier.testTag("other"))
                            }
                        }
                    }
                }
            }
        }
        settle()
        onNodeWithTag("hostname").performClick()
        settle()
        onNodeWithTag("other").performClick()
        settle()
        tester.recreate()
        settle()
        onNodeWithTag("hostname").assertIsNotFocused()
    }

    /** A field in a sheet that did not have the focus gets none, so no keyboard opens by itself. */
    @Test
    fun aFieldInASheetThatWasNotTypedIntoGetsNoFocus() = runDesktopComposeUiTest(width = 800, height = 600) {
        val tester = RecreationTester(this)
        tester.setContent {
            CompositionLocalProvider(LocalInputModeManager provides Touch) {
                val memory = rememberFocusMemory()
                PoctosTheme {
                    KeyHost(remember(memory) { ScreenKeys(memory = memory) }, screens = listOf("machine")) {
                        Overlay("Reboot", OverlayPlacement.BOTTOM_SHEET, {}) {
                            BasicTextField("", {}, Modifier.testTag("hostname").keepsFocusInSheet())
                        }
                    }
                }
            }
        }
        settle()
        tester.recreate()
        settle()
        onNodeWithTag("hostname").assertIsNotFocused()
    }

    /** Android takes the keyboard away first when the device is turned, then the window. */
    @Test
    fun aKeyboardThatClosesRightBeforeTheWindowComesBack() = runDesktopComposeUiTest(width = 800, height = 600) {
        var keyboard by mutableStateOf(300)
        val controller = FakeKeyboard()
        locking(reader = false, { keyboard }, controller) { BasicTextField("x", {}, Modifier.focusPlace("filter", field = true)) }
        onNodeWithTag("filter").performClick()
        waitForIdle()
        keyboard = 0
        waitForIdle()
        controller.hidden = 0
        lockAndUnlock {}
        onNodeWithTag("filter").assertIsFocused()
        assertEquals(0, controller.hidden)
    }

    /** On a tablet the pane beside the sheet stays there for a screen reader, which went to it. */
    @Test
    fun aSheetTakesTheScreenReaderToItsTitle() = runDesktopComposeUiTest(width = 800, height = 600) {
        var sheet by mutableStateOf(false)
        locking(reader = true, { 0 }, FakeKeyboard()) {
            TextButton({ sheet = true }, Modifier.focusPlace("behind")) { Text("behind") }
            if (sheet) Overlay("Reboot machine", OverlayPlacement.BOTTOM_SHEET, { sheet = false }) { Text("inside") }
        }
        onNodeWithTag("behind").performClick()
        settle()
        onNodeWithText("Reboot machine").assertIsFocused()
    }

    /** TalkBack may have chosen the first text of the pane beside the sheet before it hears of the sheet's title. */
    @Test
    fun aScreenReaderBesideASheetIsBroughtToItOnce() = runDesktopComposeUiTest(width = 800, height = 600) {
        val clock = TestTimeSource()
        val memory = FocusMemory().also { it.clock = clock }
        val broughtFrom = mutableListOf<String?>()
        memory.bringReader = { broughtFrom.add(it) }
        var sheet by mutableStateOf(false)
        setContent {
            CompositionLocalProvider(
                LocalScreenReader provides true,
                LocalInputModeManager provides Touch,
                LocalScreenKeys provides ScreenKeys(memory = memory),
            ) {
                PoctosTheme {
                    TextButton({ sheet = true }, Modifier.focusPlace("opener").focusAfter(sheet)) { Text("open") }
                    if (sheet) Overlay("Log line", OverlayPlacement.BOTTOM_SHEET, { sheet = false }) { Text("inside") }
                }
            }
        }
        sheet = true
        settle()
        onNodeWithText("Log line").assertIsFocused()
        runOnIdle { memory.readerAt("machine-title") }
        // The user goes there.
        runOnIdle { memory.readerAt("machine-title") }
        assertEquals(listOf<String?>("machine-title"), broughtFrom)
        sheet = false
        settle()
        onNodeWithTag("opener").assertIsFocused()
        runOnIdle { memory.readerAt("home") }
        runOnIdle { memory.readerAt("home") }
        assertEquals(listOf<String?>("machine-title", "home"), broughtFrom, "back to what opened it")
        sheet = true
        settle()
        clock += 10.seconds
        runOnIdle { memory.readerAt("machine-title") }
        assertEquals(2, broughtFrom.size, "long after it opened")
    }

    /** Where the screen reader is already no event comes, and its next step is the user's. */
    @Test
    fun aScreenReaderThatIsThereIsNotBroughtBack() = runDesktopComposeUiTest(width = 800, height = 600) {
        val memory = FocusMemory()
        val broughtFrom = mutableListOf<String?>()
        memory.bringReader = { broughtFrom.add(it) }
        memory.readerIsThere = { true }
        setContent {
            CompositionLocalProvider(
                LocalScreenReader provides true,
                LocalInputModeManager provides Touch,
                LocalScreenKeys provides ScreenKeys(memory = memory),
            ) {
                PoctosTheme { Overlay("Log line", OverlayPlacement.BOTTOM_SHEET, {}) { Text("inside") } }
            }
        }
        settle()
        runOnIdle { memory.readerAt("close") }
        assertEquals(emptyList(), broughtFrom)
    }

    /** A finger says itself where the screen reader goes. */
    @Test
    fun aFingerIsNotBroughtBack() {
        val memory = FocusMemory()
        val broughtFrom = mutableListOf<String?>()
        memory.bringReader = { broughtFrom.add(it) }
        runDesktopComposeUiTest(width = 800, height = 600) {
            setContent {
                CompositionLocalProvider(
                    LocalScreenReader provides true,
                    LocalInputModeManager provides Touch,
                    LocalScreenKeys provides ScreenKeys(memory = memory),
                ) {
                    PoctosTheme { Overlay("Log line", OverlayPlacement.BOTTOM_SHEET, {}) { Text("inside") } }
                }
            }
            settle()
            onNodeWithText("Log line").assertIsFocused()
            runOnIdle {
                memory.readerTouches()
                memory.readerAt("machine-title")
            }
            assertEquals(emptyList(), broughtFrom)
        }
    }

    /** In the middle of the list, where no header that stays at the top covers it. */
    @Test
    fun aRowOutOfSightIsScrolledToTheMiddle() = runDesktopComposeUiTest(width = 800, height = 600) {
        locking(reader = false, { 0 }, FakeKeyboard()) {
            val list = rememberLazyListState()
            PlacesInList(list) { it.removePrefix("row").toIntOrNull() }
            LazyColumn(Modifier.fillMaxSize().testTag("list"), list) {
                items(60) { TextButton({}, Modifier.height(50.dp).focusPlace("row$it")) { Text("$it") } }
            }
        }
        onNodeWithTag("list").performScrollToIndex(30)
        onNodeWithTag("row30").performSemanticsAction(SemanticsActions.RequestFocus)
        lockAndUnlock {}
        val row = onNodeWithTag("row30").assertIsFocused().fetchSemanticsNode().boundsInRoot
        assertTrue(row.top in 200f..400f, "$row")
    }

    @Test
    fun aClockStandsStillWhileTheScreenReaderIsOnIt() = runDesktopComposeUiTest(width = 800, height = 600) {
        var clock by mutableStateOf("9:12")
        val memory = FocusMemory()
        setContent {
            CompositionLocalProvider(LocalScreenReader provides true, LocalScreenKeys provides ScreenKeys(memory = memory)) {
                Text(heldWhileRead("clock", clock), Modifier.testTag("clock"))
            }
        }
        fun next(time: String) {
            clock = time
            waitForIdle()
        }
        next("9:11")
        onNodeWithTag("clock").assertTextEquals("9:11")
        runOnIdle { memory.readerAt("clock") }
        next("9:10")
        next("9:09")
        onNodeWithTag("clock").assertTextEquals("9:11")
        runOnIdle { memory.readerAt(null) }
        next("9:08")
        onNodeWithTag("clock").assertTextEquals("9:08")
    }
}
