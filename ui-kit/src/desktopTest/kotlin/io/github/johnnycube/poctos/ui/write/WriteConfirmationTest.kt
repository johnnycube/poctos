package io.github.johnnycube.poctos.ui.write

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextRange
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.ShownWrite
import io.github.johnnycube.poctos.domain.write.TypedText
import io.github.johnnycube.poctos.ui.keys.KeyHost
import io.github.johnnycube.poctos.ui.keys.KeyPane
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.keys.rememberFocusMemory
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.MarkingKeyboardPrivacy
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.assertWhole
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.theme.ThemeVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** What the sheet hands back: only the exact hostname confirms. */
@OptIn(ExperimentalTestApi::class)
class WriteConfirmationTest {
    private val confirmed = mutableListOf<Confirmation>()
    private val typed = TypedText()
    private val privacy = MarkingKeyboardPrivacy()

    private fun test(
        plan: WritePlan.Ready,
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(width = 400, height = 900, testTimeout = 5.minutes) {
        setContent {
            PoctosTheme(ThemeVariant.DARK) {
                privacy.Provide {
                    WriteConfirmation(plan, typed, "Keep running", onConfirm = { confirmed += it }, onCancel = {})
                }
            }
        }
        block()
    }

    /**
     * The typed hostname asks the keyboard not to learn it, as pock8s's typed confirmations do: a learning keyboard
     * would offer the cluster's machine names in other apps.
     */
    @Test
    fun theTypedHostnameIsAPrivateField() = test(plan()) {
        onNode(hasTestTag(TYPED_FIELD_TAG) and hasAnyAncestor(hasTestTag(MarkingKeyboardPrivacy.PRIVATE_KEYBOARD_TAG))).assertExists()
        assertEquals(1, privacy.wrapped)
    }

    /** It is typed letter by letter from what the sheet shows. */
    @Test
    fun theHostnameToTypeIsWholeAtAnyLength() = ScreenshotMatrix.render(
        ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK),
        height = 1200,
        width = 320,
        fontScale = 2f,
        content = { WriteConfirmation(plan(hostname = LONGEST_HOSTNAME), typed, "Keep running", {}, {}) },
    ) { assertWhole(LONGEST_HOSTNAME) }

    @Test
    fun onlyTheExactHostnameConfirmsAndCarriesWhatTheSheetShowed() = test(plan(unknown = "attempt-7")) {
        val field = onNode(hasSetTextAction())
        field.performTextInput("Talos-worker-2")
        actionButton().assertIsNotEnabled()
        field.performTextReplacement("talos-worker-2 ")
        actionButton().assertIsNotEnabled()
        field.performTextReplacement("talos-worker-2")
        actionButton().assertIsEnabled().performClick()
        assertEquals("talos-worker-2", assertIs<Confirmation.Typed>(confirmed.single()).text)
        assertEquals("attempt-7", confirmed.single().acknowledgedUnknown)
        val worker = WriteTarget("10.20.0.22", "talos-worker-2", controlPlane = false)
        assertEquals(ShownWrite(ClusterId("lab"), worker, MachineActionKind.REBOOT), confirmed.single().shown)
    }

    /** The caller keeps the text with its sheet: a field made again has it, a new sheet nothing, and nothing from a saved state. */
    @Test
    fun theTypedTextIsTheCallersToKeep() = runDesktopComposeUiTest(width = 400, height = 900) {
        val plan = plan()
        var kept = TypedText()
        val tester = RecreationTester(this)
        tester.setContent {
            PoctosTheme(ThemeVariant.DARK) { WriteConfirmation(plan, kept, "Keep running", {}, {}) }
        }
        onNode(hasSetTextAction()).performTextInput("talos-worker-2")
        assertEquals("talos-worker-2", kept.of(plan.shown))
        tester.recreate()
        actionButton().assertIsEnabled()
        kept = TypedText()
        tester.recreate()
        actionButton().assertIsNotEnabled()
    }

    /** The device turned while the name is typed: the field of the real sheet has the focus again, and nothing of it was saved. */
    @Test
    fun aTurnKeepsTheFocusInTheField() = runDesktopComposeUiTest(width = 400, height = 900) {
        val plan = plan()
        val tester = RecreationTester(this)
        var keyboard by mutableStateOf(0)
        tester.setContent {
            CompositionLocalProvider(LocalInputModeManager provides Touch) {
                val memory = rememberFocusMemory()
                PoctosTheme(ThemeVariant.DARK) {
                    FakeInsets(keyboard = keyboard) {
                        KeyHost(remember(memory) { ScreenKeys(memory = memory) }, screens = listOf("machine")) {
                            KeyPane(0, screen = "machine") {}
                            // As the shell shows every screen; see the same turn in `FocusMemoryTest`.
                            rememberSaveableStateHolder().SaveableStateProvider("machine") {
                                Overlay("Reboot", OverlayPlacement.BOTTOM_SHEET, {
                                }) { WriteConfirmation(plan, typed, "Keep running", {}, {}) }
                            }
                        }
                    }
                }
            }
        }
        settle()
        onNodeWithTag(TYPED_FIELD_TAG).performClick().performTextInput("talos-w")
        keyboard = 300
        settle()
        onNodeWithTag(TYPED_FIELD_TAG).assertIsFocused()
        tester.recreate { keyboard = 0 }
        settle()
        onNodeWithTag(TYPED_FIELD_TAG).assertIsFocused().assert(hasText("talos-w"))
        assertTrue("talos-w" !in tester.savedText())
    }

    /** The next letter goes where the cursor was, at the end or within the name; saved is the place, never the text. */
    @Test
    fun aTurnKeepsTheCursorWhereItWas() = runDesktopComposeUiTest(width = 400, height = 900) {
        val plan = plan()
        val tester = RecreationTester(this)
        tester.setContent {
            PoctosTheme(ThemeVariant.DARK) { WriteConfirmation(plan, typed, "Keep running", {}, {}) }
        }
        val field = onNode(hasSetTextAction())
        field.performTextInput("talos-wor")
        tester.recreate()
        field.performTextInput("er-2")
        field.assert(hasText("talos-worer-2"))
        field.performTextInputSelection(TextRange("talos-wor".length))
        tester.recreate()
        field.performTextInput("k")
        actionButton().assertIsEnabled()
        assertEquals("talos-worker-2", typed.of(plan.shown))
        assertTrue("talos-w" !in tester.savedText())
    }

    private fun DesktopComposeUiTest.settle() {
        waitForIdle()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
    }

    /** As under a finger. */
    private object Touch : InputModeManager {
        override val inputMode: InputMode = InputMode.Touch

        override fun requestInputMode(inputMode: InputMode): Boolean = false
    }

    /** Reboot and shutdown ask for the same name: what was typed for the one confirms neither the other nor the next sheet. */
    @Test
    fun aNameTypedInOneSheetConfirmsNoOther() = runDesktopComposeUiTest(width = 400, height = 900) {
        var plan by mutableStateOf(plan(MachineActionKind.SHUTDOWN), referentialEqualityPolicy())
        setContent {
            PoctosTheme(ThemeVariant.DARK) { WriteConfirmation(plan, typed, "Keep running", {}, {}) }
        }
        onNode(hasSetTextAction()).performTextInput("talos-worker-2")
        plan = plan()
        waitForIdle()
        actionButton().assertIsNotEnabled()
        onNode(hasSetTextAction()).performTextInput("talos-worker-2")
        actionButton().assertIsEnabled()
        // Opened again for the same reboot, by a screen that kept the text.
        plan = plan()
        waitForIdle()
        actionButton().assertIsNotEnabled()
    }

    /** A machine without a name is confirmed by nothing, not by typing nothing. */
    @Test
    fun aBlankHostnameIsNeverConfirmed() = test(plan(MachineActionKind.SHUTDOWN, hostname = "")) {
        onNode(hasText("Shut down", substring = true) and hasClickAction()).assertIsNotEnabled()
    }

    /** The label carries a hostname from the cluster; a direction override is shown, and spoken, as its code point. */
    @Test
    fun theLabelShowsAndSpeaksAHostnameAsUntrustedText() =
        test(plan(MachineActionKind.SHUTDOWN, hostname = "talos-\u202Erekrow")) {
            onNode(hasSetTextAction()).performTextInput("talos-\u202Erekrow")
            onNode(hasText("Shut down talos-‹U+202E›rekrow") and hasClickAction()).assertIsEnabled()
        }

    private fun DesktopComposeUiTest.actionButton() = onNode(hasText(ACTION) and hasClickAction())

    private companion object {
        const val ACTION = "Reboot talos-worker-2"
    }
}
