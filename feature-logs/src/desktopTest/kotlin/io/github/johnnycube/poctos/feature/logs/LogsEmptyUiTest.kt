package io.github.johnnycube.poctos.feature.logs

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import io.github.johnnycube.poctos.ui.empty.EmptyStateTags
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A log without lines says which of three cases it is (Q117), each with what helps; a screen reader hears one heading. */
class LogsEmptyUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.LIGHT)

    /** Filtered to nothing: "Clear the filter" empties the field and tells the ViewModel. */
    @Test
    fun aFilterThatMatchesNothingOffersToClearIt() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.filteredEmpty, intents::add, { true }) }) {
            assertReads("No line matches", "Clear it to see every line.")
            onNode(hasText("Clear the filter") and hasClickAction()).performClick()
            assertEquals(LogsIntent.FilterChanged(""), intents.last())
        }
    }

    /** Not loaded yet: the node has written nothing since the log opened. Nothing to press; lines come by themselves. */
    @Test
    fun aLogWithoutLinesYetSaysTheyComeByThemselves() {
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.quiet, {}, { true }) }) {
            assertReads("No lines yet", "as the node writes them")
            onNode(hasText("Follow again") and hasClickAction()).assertDoesNotExist()
        }
    }

    /** Nothing exists: the node ended the log without a line. Follow again asks once more. */
    @Test
    fun aLogThatEndedEmptyOffersToFollowAgain() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.endedEmpty, intents::add, { true }) }) {
            assertReads("The log ended without lines", "without a line")
            onNode(hasText("Follow again") and hasClickAction()).performClick()
            assertEquals(LogsIntent.Retry, intents.last())
        }
    }

    /** An error keeps its own block: the failure's sentence, never an empty state. */
    @Test
    fun aFailureIsNoEmptyLog() {
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.refused, {}, { true }) }) {
            onNodeWithTag(EmptyStateTags.TEXT).assertDoesNotExist()
            onNodeWithTag(LogsTags.FAILURE).assertExists()
        }
    }

    private fun SemanticsNodeInteractionsProvider.assertReads(title: String, sentence: String) {
        val config = onNodeWithTag(EmptyStateTags.TEXT).fetchSemanticsNode().config
        val texts = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertEquals(title, texts.first())
        assertTrue(texts.size == 2 && sentence in texts[1], "\"$sentence\" in $texts")
        assertTrue(config.contains(SemanticsProperties.Heading))
    }
}
