package io.github.johnnycube.poctos.feature.logs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.swipeDown
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.Themed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LogsUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
    private val medium = ScreenshotVariant(ScreenshotSize.MEDIUM, ScreenshotTheme.DARK)

    /** Scrolling back pauses at once, before the ViewModel answers; the pill follows again. */
    @Test
    fun scrollingBackPausesAndThePillFollowsAgain() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.kubelet, intents::add, {}) }) {
            onNodeWithTag(FOLLOW_PILL_TAG).assertDoesNotExist()
            onNodeWithTag(LOG_LIST_TAG).performTouchInput { swipeDown() }
            waitForIdle()
            assertEquals(LogsIntent.Pause, intents.first())
            onNodeWithTag(FOLLOW_PILL_TAG).performClick()
            assertEquals(LogsIntent.Follow, intents.last())
        }
    }

    /** Follow and Wrap are chips a keyboard and a screen reader reach; each says whether it is on. */
    @Test
    fun theChipsPauseFollowAndWrap() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(medium, content = { LogsScreen(LogSamples.kubelet, intents::add, {}) }) {
            onNodeWithTag(LogsTags.FOLLOW).assertIsSelected().performClick()
            // A line to a row on a medium window until the user chooses.
            onNodeWithTag(LogsTags.WRAP).assertIsNotSelected().performClick()
        }
        assertEquals(listOf(LogsIntent.Pause, LogsIntent.ToggleWrap(wrapping = false)), intents)
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.paused, intents::add, {}) }) {
            onNodeWithTag(LogsTags.FOLLOW).assertIsNotSelected().performClick()
            onNodeWithTag(LogsTags.WRAP).assertIsSelected()
        }
        assertEquals(LogsIntent.Follow, intents.last())
    }

    /** Copy hands the lines shown to the sensitive copy, and the screen says what it took. */
    @Test
    fun copyGivesTheLinesShownToTheSensitiveCopy() {
        val intents = mutableListOf<LogsIntent>()
        val copied = mutableListOf<String>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.filtered, intents::add, copied::add) }) {
            onNodeWithTag(LogsTags.COPY).performClick()
        }
        val lines = LogSamples.filtered.rows.map { (it as LogRow.Line).line.text }
        assertEquals(listOf(lines.joinToString("\n")), copied)
        assertEquals(LogsIntent.Copied(lines.size, lines.size), intents.single())
    }

    @Test
    fun aTapOpensALineAndItsCopyIsSensitiveToo() {
        val intents = mutableListOf<LogsIntent>()
        val copied = mutableListOf<String>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.kernel, intents::add, {}) }) {
            onNodeWithTag(logRowTag(0)).performClick()
        }
        assertEquals(LogsIntent.OpenLine(0), intents.single())
        val line = LogRow.Line(0, LogLine("kern: info: a line"))
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.kernel.copy(selected = line), intents::add, copied::add) }) {
            onNodeWithTag(LINE_SHEET_TAG).assertExists()
            onNodeWithText("Copy line").performClick()
        }
        assertEquals(listOf("kern: info: a line"), copied)
    }

    /** A stream that stopped keeps its lines under the banner; Follow again asks again. */
    @Test
    fun aStoppedStreamOffersToFollowAgain() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.broke, intents::add, {}) }) {
            onNodeWithText("cannot be reached", substring = true).assertExists()
            onNodeWithTag(logRowTag(39)).assertExists()
            onNodeWithText("Follow again").performClick()
        }
        assertEquals(LogsIntent.Retry, intents.single())
    }

    @Test
    fun aLocalNetworkRefusalOffersToGrantAccess() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.localNetwork, intents::add, {}) }) {
            onNodeWithText("Grant access").performClick()
        }
        assertEquals(LogsIntent.Resolve, intents.single())
    }

    /** The filter's text survives a rotation, typed or not yet answered by the ViewModel. */
    @Test
    fun theFilterSurvivesARecreation() = runDesktopComposeUiTest(width = 400, height = 860) {
        var state by mutableStateOf(LogSamples.kubelet)
        val intents = mutableListOf<LogsIntent>()
        val recreation = RecreationTester(this)
        recreation.setContent { Themed(compact) { LogsScreen(state, { intents += it }, {}) } }
        onNodeWithTag(LogsTags.FILTER).performTextInput("error")
        assertEquals(LogsIntent.FilterChanged("error"), intents.last())
        state = state.copy(filter = "error")
        recreation.recreate()
        onNodeWithTag(LogsTags.FILTER).assertTextContains("error")
        assertTrue(onAllNodes(hasTestTag(LogsTags.FILTER)).fetchSemanticsNodes().size == 1)
    }
}
