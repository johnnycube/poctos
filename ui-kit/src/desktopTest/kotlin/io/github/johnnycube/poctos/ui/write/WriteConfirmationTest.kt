package io.github.johnnycube.poctos.ui.write

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.ui.keys.KeyHost
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.testing.MarkingKeyboardPrivacy
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.theme.ThemeVariant
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.minutes

/** What each friction hands back: a tap never confirms a hold, a short hold neither, and a typed hostname must match. */
@OptIn(ExperimentalTestApi::class)
class WriteConfirmationTest {
    private val confirmed = mutableListOf<Confirmation>()
    private val privacy = MarkingKeyboardPrivacy()

    /** When the next key event happened, if not just now; the platform's time of it, which a desktop test has not. */
    private var stamp: (now: Long) -> Long? = { it }
    private var unlocked = true

    private fun test(
        friction: WriteFriction,
        effects: CoroutineContext = EmptyCoroutineContext,
        acknowledged: String? = null,
        action: String = ACTION,
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(width = 400, height = 900, effectContext = effects, testTimeout = 5.minutes) {
        val keys = ScreenKeys(unlocked = { unlocked }, eventTime = { stamp(mainClock.currentTime) })
        setContent {
            PoctosTheme(ThemeVariant.DARK) {
                privacy.Provide {
                    KeyHost(keys, Modifier.verticalScroll(rememberScrollState())) {
                        WriteConfirmation(
                            friction,
                            shownAction ?: action,
                            "Keep running",
                            onConfirm = { confirmed += it },
                            onCancel = {},
                            modifier = Modifier.padding(bottom = 3_000.dp),
                            acknowledgedUnknown = shownAttempt ?: acknowledged,
                        )
                    }
                }
            }
        }
        block()
    }

    private var shownAction by mutableStateOf<String?>(null)
    private var shownAttempt by mutableStateOf<String?>(null)

    private fun DesktopComposeUiTest.state() =
        onNode(hasStateDescription("Press and hold") or hasStateDescription("Keep holding, 1 second") or hasStateDescription("Let go to confirm"))
            .fetchSemanticsNode().config[SemanticsProperties.StateDescription]

    private fun held(): Confirmation.Held = assertIs<Confirmation.Held>(confirmed.single())

    @Test
    fun aTapDoesNotConfirmAHold() = test(WriteFriction.Hold) {
        onNodeWithContentDescription(ACTION).performClick()
        mainClock.advanceTimeBy(2_000)
        assertEquals(emptyList(), confirmed)
    }

    @Test
    fun aHoldShorterThanASecondDoesNotConfirm() = test(WriteFriction.Hold) {
        onNodeWithContentDescription(ACTION).performTouchInput {
            down(center)
            advanceEventTime(600)
            up()
        }
        mainClock.advanceTimeBy(2_000)
        assertEquals(emptyList(), confirmed)
    }

    @Test
    fun aHeldSecondConfirmsOnceAndCarriesTheUnknownAttempt() = test(WriteFriction.Hold, acknowledged = "attempt-7") {
        mainClock.autoAdvance = false
        onNodeWithContentDescription(ACTION).performTouchInput { down(center) }
        mainClock.advanceTimeBy(1_200)
        onNodeWithContentDescription(ACTION).performTouchInput { up() }
        mainClock.advanceTimeBy(500)
        assertEquals("attempt-7", held().acknowledgedUnknown)
    }

    /** Only the release confirms: the second may be over for long. */
    @Test
    fun aHoldThatIsNeverLetGoDoesNotConfirm() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        onNodeWithContentDescription(ACTION).performTouchInput { down(center) }
        mainClock.advanceTimeBy(30_000)
        assertEquals(emptyList(), confirmed)
        assertEquals("Let go to confirm", state())
    }

    /** What the platform says of the times counts, not when the events come here. */
    @Test
    fun aKeyIsJudgedByThePlatformsTimes() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        val button = onNodeWithContentDescription(ACTION)
        button.requestFocus()
        fun hold(pressed: Long?, released: Long?) {
            stamp = { pressed }
            button.performKeyInput { keyDown(Key.Enter) }
            mainClock.advanceTimeBy(1_500)
            stamp = { released }
            button.performKeyInput { keyUp(Key.Enter) }
            mainClock.advanceTimeBy(500)
        }
        hold(5_000, 5_922)
        hold(5_000, 5_999)
        hold(5_000, 3_000)
        hold(null, 9_000)
        hold(5_000, null)
        hold(null, null)
        assertEquals(emptyList(), confirmed)
        hold(5_000, 6_000)
        held()
    }

    /** Reviews H1 and H5: without the platform's word a repeat may be a new press, and a window lost without a frame counts too. */
    @OptIn(InternalComposeUiApi::class)
    @Test
    fun aRepeatOfUnknownOriginAndALostWindowDoNotConfirm() {
        val window = object : WindowInfo {
            override var isWindowFocused by mutableStateOf(true)
        }
        runDesktopComposeUiTest(width = 400, height = 400, testTimeout = 5.minutes) {
            val keys = ScreenKeys(eventTime = { mainClock.currentTime })
            setContent {
                PoctosTheme(ThemeVariant.DARK) {
                    CompositionLocalProvider(LocalWindowInfo provides window) {
                        KeyHost(keys) { WriteConfirmation(WriteFriction.Hold, ACTION, "Keep running", { confirmed += it }, {}) }
                    }
                }
            }
            mainClock.autoAdvance = false
            val button = onNodeWithContentDescription(ACTION)
            button.requestFocus()
            fun key(type: KeyEventType) = button.performKeyPress(KeyEvent(Key.Enter, type))
            key(KeyEventType.KeyDown)
            mainClock.advanceTimeBy(1_200)
            key(KeyEventType.KeyDown)
            key(KeyEventType.KeyUp)
            assertEquals(emptyList(), confirmed, "a repeat")
            mainClock.advanceTimeBy(500)
            button.performTouchInput { down(center) }
            mainClock.advanceTimeBy(1_200)
            window.isWindowFocused = false
            button.performTouchInput { up() }
            assertEquals(emptyList(), confirmed, "a lost window")
        }
    }

    /** Another machine or another unknown attempt is another question, also when it comes back to the first. */
    @Test
    fun aHoldAnswersOnlyTheQuestionItBeganWith() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        for (change in listOf({ shownAction = "Reboot talos-worker-3" }, { shownAttempt = "attempt-8" })) {
            onNodeWithText("Keep running").requestFocus()
            val button = onNode(hasStateDescription("Press and hold"))
            button.requestFocus()
            button.performKeyInput { keyDown(Key.Enter) }
            mainClock.advanceTimeBy(1_500)
            assertEquals("Let go to confirm", state())
            change()
            mainClock.advanceTimeBy(100)
            assertEquals("Press and hold", state())
            onNode(hasStateDescription("Press and hold")).requestFocus()
            onNode(hasStateDescription("Press and hold")).performKeyInput { keyUp(Key.Enter) }
            mainClock.advanceTimeBy(500)
            assertEquals(emptyList(), confirmed)
        }
    }

    /** The button must not shrink from under the finger: every step's words have their room from the start. */
    @Test
    fun theButtonKeepsItsSizeThroughAHold() = test(WriteFriction.Hold, action = "Reboot a") {
        mainClock.autoAdvance = false
        fun bounds() = onNodeWithContentDescription("Reboot a").fetchSemanticsNode().boundsInRoot
        val idle = bounds()
        onNodeWithContentDescription("Reboot a").performTouchInput { down(center) }
        mainClock.advanceTimeBy(500)
        assertEquals(idle, bounds())
        mainClock.advanceTimeBy(1_000)
        assertEquals(idle, bounds())
        assertEquals("Let go to confirm", state())
    }

    /** Let go over the button, but after a moment beside it, or with a second finger on it in between. */
    @Test
    fun aFingerThatLeftOrWasNotAloneDoesNotConfirm() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        val button = onNodeWithContentDescription(ACTION)
        val between = listOf<TouchInjectionScope.() -> Unit>(
            {
                moveTo(0, Offset(center.x, -300f))
                moveTo(0, center)
            },
            {
                down(1, centerLeft + Offset(5f, 0f))
                up(1)
            },
        )
        for ((number, act) in between.withIndex()) {
            button.performTouchInput { down(0, center) }
            mainClock.advanceTimeBy(1_500)
            button.performTouchInput { act() }
            mainClock.advanceTimeBy(1_500)
            button.performTouchInput { up(0) }
            mainClock.advanceTimeBy(500)
            assertEquals(emptyList(), confirmed, "case $number")
        }
    }

    /** The finger stays on the button all the while, and its move belongs to the scroll. */
    @Test
    fun aFingerThatScrollsDoesNotConfirm() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        val button = onNodeWithContentDescription(ACTION)
        button.performTouchInput { down(bottomCenter - Offset(0f, 2f)) }
        mainClock.advanceTimeBy(1_500)
        button.performTouchInput { repeat(4) { moveBy(Offset(0f, -10f)) } }
        mainClock.advanceTimeBy(100)
        button.performTouchInput { up() }
        mainClock.advanceTimeBy(500)
        assertEquals(emptyList(), confirmed)
    }

    @Test
    fun aFocusThatLeftAndCameBackDoesNotConfirm() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        val button = onNodeWithContentDescription(ACTION)
        button.requestFocus()
        button.performKeyInput { keyDown(Key.Enter) }
        mainClock.advanceTimeBy(1_500)
        onNodeWithText("Keep running").requestFocus()
        button.requestFocus()
        button.performKeyInput { keyUp(Key.Enter) }
        mainClock.advanceTimeBy(500)
        assertEquals(emptyList(), confirmed)
    }

    /** The lock counts at once, the screen goes with the next frame. */
    @Test
    fun aReleaseAfterTheLockDoesNotConfirm() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        val button = onNodeWithContentDescription(ACTION)
        button.performTouchInput { down(center) }
        mainClock.advanceTimeBy(1_500)
        unlocked = false
        button.performTouchInput { up() }
        assertEquals(emptyList(), confirmed)
    }

    /** A button held by a key and by a finger is held by neither, however long each of them stays. */
    @Test
    fun aKeyAndAFingerAtOnceDoNotConfirm() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        val button = onNodeWithContentDescription(ACTION)
        button.requestFocus()
        button.performKeyInput { keyDown(Key.Enter) }
        mainClock.advanceTimeBy(1_500)
        button.performTouchInput { down(center) }
        mainClock.advanceTimeBy(1_500)
        button.performTouchInput { up() }
        button.performKeyInput { keyUp(Key.Enter) }
        mainClock.advanceTimeBy(500)
        assertEquals(emptyList(), confirmed)
    }

    /** TalkBack's double tap and hold may come as its action and as a touch: one gesture, one confirmation. */
    @Test
    fun theLongPressOfAScreenReaderEndsTheTouchThatCameWithIt() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        val button = onNodeWithContentDescription(ACTION)
        button.performTouchInput { down(center) }
        mainClock.advanceTimeBy(1_500)
        button.performSemanticsAction(SemanticsActions.OnLongClick)
        mainClock.advanceTimeBy(100)
        button.performTouchInput { up() }
        mainClock.advanceTimeBy(500)
        held()
    }

    @Test
    fun aShortPressDoesNotConfirmWithAnimationsOff() = shortPressAt(animatorScale = 0f)

    @Test
    fun aShortPressDoesNotConfirmWithFastAnimations() = shortPressAt(animatorScale = 0.5f)

    private fun shortPressAt(animatorScale: Float) = test(WriteFriction.Hold, scale(animatorScale)) {
        mainClock.autoAdvance = false
        onNodeWithContentDescription(ACTION).performTouchInput { down(center) }
        mainClock.advanceTimeBy(600)
        onNodeWithContentDescription(ACTION).performTouchInput { up() }
        mainClock.advanceTimeBy(2_000)
        assertEquals(emptyList(), confirmed, "a 600 ms press at animator scale $animatorScale")
    }

    @Test
    fun aHeldSecondStillConfirmsWithAnimationsOff() = test(WriteFriction.Hold, scale(0f)) {
        mainClock.autoAdvance = false
        onNodeWithContentDescription(ACTION).performTouchInput { down(center) }
        mainClock.advanceTimeBy(900)
        assertEquals(emptyList(), confirmed, "not before the second is over")
        mainClock.advanceTimeBy(300)
        assertEquals(emptyList(), confirmed, "not before it is let go")
        onNodeWithContentDescription(ACTION).performTouchInput { up() }
        mainClock.advanceTimeBy(500)
        held()
    }

    @Test
    fun theHoldIsAnnouncedWhileItRuns() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        val button = onNodeWithContentDescription(ACTION)
        assertEquals("Press and hold", button.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        button.performTouchInput { down(center) }
        mainClock.advanceTimeBy(100)
        assertEquals("Keep holding, 1 second", button.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        mainClock.advanceTimeBy(1_000)
        assertEquals("Let go to confirm", button.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        assertEquals(LiveRegionMode.Polite, button.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
        button.performTouchInput { up() }
        mainClock.advanceTimeBy(300)
        assertEquals("Press and hold", button.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
    }

    @Test
    fun aKeyboardConfirmsByHoldingEnterSpaceOrTheDpadCentreForASecond() {
        for (key in listOf(Key.Enter, Key.Spacebar, Key.DirectionCenter)) {
            confirmed.clear()
            test(WriteFriction.Hold) {
                mainClock.autoAdvance = false
                val button = onNodeWithContentDescription(ACTION)
                button.requestFocus()
                button.performKeyInput { keyDown(key) }
                mainClock.advanceTimeBy(500)
                button.performKeyInput { keyUp(key) }
                mainClock.advanceTimeBy(2_000)
                assertEquals(emptyList(), confirmed, "a short $key")

                button.performKeyInput { keyDown(key) }
                mainClock.advanceTimeBy(1_200)
                button.performKeyInput { keyUp(key) }
                mainClock.advanceTimeBy(500)
                held()
            }
        }
    }

    @Test
    fun aKeyboardHoldEndsWhenTheFocusMovesOn() = test(WriteFriction.Hold) {
        mainClock.autoAdvance = false
        val button = onNodeWithContentDescription(ACTION)
        button.requestFocus()
        button.performKeyInput { keyDown(Key.Enter) }
        mainClock.advanceTimeBy(300)
        onNodeWithText("Keep running").requestFocus()
        mainClock.advanceTimeBy(2_000)
        assertEquals(emptyList(), confirmed)
    }

    @Test
    fun aScreenReaderConfirmsAHoldWithItsLongPress() = test(WriteFriction.Hold) {
        onNodeWithContentDescription(ACTION).performSemanticsAction(SemanticsActions.OnLongClick)
        held()
    }

    /**
     * The typed hostname asks the keyboard not to learn it (pock8s's typed confirmations, A4 security review L1,
     * for uniformity): a learning keyboard would offer the cluster's machine names in other apps.
     */
    @Test
    fun theTypedHostnameIsAPrivateField() = test(WriteFriction.TypedHostname("talos-worker-2")) {
        onNode(hasTestTag(TYPED_FIELD_TAG) and hasAnyAncestor(hasTestTag(MarkingKeyboardPrivacy.PRIVATE_KEYBOARD_TAG))).assertExists()
        assertEquals(1, privacy.wrapped)
    }

    /** A hold has no field, and nothing asks the keyboard for anything. */
    @Test
    fun aHoldWrapsNothing() = test(WriteFriction.Hold) {
        assertEquals(0, privacy.wrapped)
    }

    @Test
    fun onlyTheExactHostnameConfirms() = test(WriteFriction.TypedHostname("talos-worker-2")) {
        val field = onNode(hasSetTextAction())
        field.performTextInput("Talos-worker-2")
        actionButton().assertIsNotEnabled()
        field.performTextReplacement("talos-worker-2 ")
        actionButton().assertIsNotEnabled()
        field.performTextReplacement("talos-worker-2")
        actionButton().assertIsEnabled().performClick()
        assertEquals("talos-worker-2", assertIs<Confirmation.Typed>(confirmed.single()).text)
    }

    /** The caller keeps the text: a field made again has what the caller gives it, and nothing from a saved state (review M2). */
    @Test
    fun theTypedTextIsTheCallersToKeep() = runDesktopComposeUiTest(width = 400, height = 900) {
        var kept = ""
        val tester = RecreationTester(this)
        tester.setContent {
            PoctosTheme(ThemeVariant.DARK) {
                WriteConfirmation(WriteFriction.TypedHostname("talos-worker-2"), ACTION, "Keep running", {}, {}, typed = kept, onTyped = { kept = it })
            }
        }
        onNode(hasSetTextAction()).performTextInput("talos-worker-2")
        assertEquals("talos-worker-2", kept)
        tester.recreate()
        actionButton().assertIsEnabled()
        kept = ""
        tester.recreate()
        actionButton().assertIsNotEnabled()
    }

    /** Review L1: a machine without a name is confirmed by nothing, not by typing nothing. */
    @Test
    fun aBlankHostnameIsNeverConfirmed() = test(WriteFriction.TypedHostname(""), action = "Shut down") {
        onNode(hasText("Shut down") and hasClickAction()).assertIsNotEnabled()
    }

    /** Review L2: the label carries a hostname from the cluster; a direction override is shown, and spoken, as its code point. */
    @Test
    fun theLabelShowsAndSpeaksAHostnameAsUntrustedText() = test(WriteFriction.Hold, action = "Reboot talos-\u202Erekrow") {
        onNodeWithContentDescription("Reboot talos-‹U+202E›rekrow").performSemanticsAction(SemanticsActions.OnLongClick)
        held()
        onNodeWithText("Reboot talos-‹U+202E›rekrow").assertExists()
    }

    @Test
    fun aTypedConfirmationsLabelIsUntrustedTextToo() =
        test(WriteFriction.TypedHostname("talos-\u202Erekrow"), action = "Shut down talos-\u202Erekrow") {
            onNode(hasSetTextAction()).performTextInput("talos-\u202Erekrow")
            onNode(hasText("Shut down talos-‹U+202E›rekrow") and hasClickAction()).assertIsEnabled()
        }

    private fun DesktopComposeUiTest.actionButton() = onNode(hasText(ACTION) and hasClickAction())

    private fun scale(factor: Float): CoroutineContext = object : MotionDurationScale {
        override val scaleFactor: Float = factor
    }

    private companion object {
        const val ACTION = "Reboot talos-worker-2"
    }
}
