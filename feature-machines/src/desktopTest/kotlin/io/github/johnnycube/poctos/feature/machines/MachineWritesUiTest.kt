package io.github.johnnycube.poctos.feature.machines

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.theme.ThemeVariant
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Actions of a machine: writes are disabled outside the window, open inside it, and an unknown outcome has no retry. */
@OptIn(ExperimentalTestApi::class)
class MachineWritesUiTest {
    private val intents = mutableListOf<WriteIntent>()

    @Test
    fun outsideTheWindowTheWritesAreDisabledAndTheWindowCanBeOpened() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(WriteSamples.closed, { intents += it }) } }
        MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertIsNotEnabled() }
        onNodeWithTag(WriteTags.OPEN_WINDOW).assertIsEnabled().performClick()
        assertEquals(listOf<WriteIntent>(WriteIntent.OpenWindow), intents)
    }

    @Test
    fun insideTheWindowEachWriteOpensItsSheetAndTheWindowCanBeClosed() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(WriteSamples.open, { intents += it }) } }
        onNodeWithTag(WriteTags.action(MachineActionKind.SHUTDOWN)).assertIsEnabled().performClick()
        onNodeWithTag(WriteTags.CLOSE_WINDOW).performClick()
        assertEquals(listOf(WriteIntent.Start(MachineActionKind.SHUTDOWN), WriteIntent.CloseWindow), intents)
    }

    @Test
    fun aReaderSeesWhyItCannotWrite() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(WriteSamples.reader, { intents += it }) } }
        MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertDoesNotExist() }
        onNodeWithTag(WriteTags.OPEN_WINDOW).assertDoesNotExist()
        onNodeWithText("os:reader", substring = true).assertExists()
    }

    @Test
    fun whileAWriteIsFollowedNoOtherStarts() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(WriteSamples.leaving, { intents += it }) } }
        MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertIsNotEnabled() }
    }

    @Test
    fun anUnknownOutcomeOffersNoRetry() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent {
            PoctosTheme(ThemeVariant.DARK) {
                MachineActions(WriteSamples.lastUnknown, { intents += it })
                MachineWriteOverlay(WriteSamples.unknown, { intents += it }, OverlayPlacement.forPalette(LayoutClass.COMPACT))
            }
        }
        // The words ask to check before trying again; no button offers to.
        for (words in listOf("Retry", "Try again", "Send again", "Reboot talos")) {
            onNode(hasClickAction() and hasText(words, substring = true, ignoreCase = true)).assertDoesNotExist()
        }
        onNodeWithText("Outcome unknown").assertExists()
    }
}
