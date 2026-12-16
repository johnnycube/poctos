package io.github.johnnycube.poctos.ui.write

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.ui.testing.MarkingKeyboardPrivacy
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.theme.ThemeVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.minutes

/** What the sheet hands back: only the exact hostname confirms. */
@OptIn(ExperimentalTestApi::class)
class WriteConfirmationTest {
    private val confirmed = mutableListOf<Confirmation>()
    private val privacy = MarkingKeyboardPrivacy()

    private fun test(
        friction: WriteFriction,
        acknowledged: String? = null,
        action: String = ACTION,
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(width = 400, height = 900, testTimeout = 5.minutes) {
        setContent {
            PoctosTheme(ThemeVariant.DARK) {
                privacy.Provide {
                    WriteConfirmation(
                        friction,
                        action,
                        "Keep running",
                        onConfirm = { confirmed += it },
                        onCancel = {},
                        acknowledgedUnknown = acknowledged,
                    )
                }
            }
        }
        block()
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

    @Test
    fun onlyTheExactHostnameConfirmsAndCarriesTheUnknownAttempt() = test(
        WriteFriction.TypedHostname("talos-worker-2"),
        acknowledged = "attempt-7",
    ) {
        val field = onNode(hasSetTextAction())
        field.performTextInput("Talos-worker-2")
        actionButton().assertIsNotEnabled()
        field.performTextReplacement("talos-worker-2 ")
        actionButton().assertIsNotEnabled()
        field.performTextReplacement("talos-worker-2")
        actionButton().assertIsEnabled().performClick()
        assertEquals("talos-worker-2", assertIs<Confirmation.Typed>(confirmed.single()).text)
        assertEquals("attempt-7", confirmed.single().acknowledgedUnknown)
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

    /** Reboot and shutdown ask for the same name: what was typed for the one must not confirm the other (review of P2-35, L1). */
    @Test
    fun aNameTypedForOneActionDoesNotConfirmTheOther() = runDesktopComposeUiTest(width = 400, height = 900) {
        var action by mutableStateOf("Shut down talos-worker-2")
        setContent {
            PoctosTheme(ThemeVariant.DARK) {
                WriteConfirmation(WriteFriction.TypedHostname("talos-worker-2"), action, "Keep running", {}, {})
            }
        }
        onNode(hasSetTextAction()).performTextInput("talos-worker-2")
        action = ACTION
        waitForIdle()
        actionButton().assertIsNotEnabled()
    }

    /** Review L1: a machine without a name is confirmed by nothing, not by typing nothing. */
    @Test
    fun aBlankHostnameIsNeverConfirmed() = test(WriteFriction.TypedHostname(""), action = "Shut down") {
        onNode(hasText("Shut down") and hasClickAction()).assertIsNotEnabled()
    }

    /** Review L2: the label carries a hostname from the cluster; a direction override is shown, and spoken, as its code point. */
    @Test
    fun theLabelShowsAndSpeaksAHostnameAsUntrustedText() =
        test(WriteFriction.TypedHostname("talos-\u202Erekrow"), action = "Shut down talos-\u202Erekrow") {
            onNode(hasSetTextAction()).performTextInput("talos-\u202Erekrow")
            onNode(hasText("Shut down talos-‹U+202E›rekrow") and hasClickAction()).assertIsEnabled()
        }

    private fun DesktopComposeUiTest.actionButton() = onNode(hasText(ACTION) and hasClickAction())

    private companion object {
        const val ACTION = "Reboot talos-worker-2"
    }
}
