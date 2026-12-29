package io.github.johnnycube.poctos.feature.logs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.ui.layout.ListEndRoom
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.endOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The newest lines of a log can be reached, whatever the system draws over the window's bottom, and a log that follows shows them. */
@OptIn(ExperimentalTestApi::class)
class LogEndTest {
    private val rows = LogSamples.rows(Fixtures.serviceLog("kubelet", lines = 200))
    private val following = LogSamples.kubelet.copy(rows = rows, bufferedLines = rows.size)
    private var keyboard by mutableStateOf(0)

    private fun log(size: ScreenshotSize, state: () -> LogsState, block: DesktopComposeUiTest.() -> Unit) = ScreenshotMatrix.render(
        ScreenshotVariant(size, ScreenshotTheme.DARK),
        content = { FakeInsets(keyboard = keyboard) { LogsScreen(state(), {}, { true }) } },
        block = block,
    )

    /** Where the newest line ends. */
    private fun DesktopComposeUiTest.newest(of: List<LogRow> = rows): Dp =
        onNodeWithTag(logRowTag(of.last().key)).assertIsDisplayed().getUnclippedBoundsInRoot().bottom

    /** Each new batch brings its last line to the same place, above the room for the taskbar. */
    @Test
    fun aLogThatFollowsRestsAboveTheRoomForTheTaskbar() {
        var state by mutableStateOf(following.copy(rows = rows.dropLast(20)))
        log(ScreenshotSize.EXPANDED, { state }) {
            assertEquals(800.dp - ListEndRoom, newest(state.rows))
            state = following
            waitForIdle()
            assertEquals(800.dp - ListEndRoom, newest())
        }
    }

    /** The keyboard opens for the filter: the newest lines lay under it until the next one came. */
    @Test
    fun aLogThatFollowsStaysAtItsEndWhileTheKeyboardOpensAndCloses() {
        val rooms = mapOf(ScreenshotSize.COMPACT to 8.dp, ScreenshotSize.MEDIUM to 8.dp, ScreenshotSize.EXPANDED to ListEndRoom)
        for ((size, room) in rooms) {
            log(size, { following }) {
                assertEquals(size.height.dp - room, newest(), "$size")
                keyboard = 400
                waitForIdle()
                assertEquals((size.height - 400 - 8).dp, newest(), "$size, above the keyboard")
                onNodeWithTag(LogsTags.FILTER).assertIsDisplayed()
                keyboard = 0
                waitForIdle()
                assertEquals(size.height.dp - room, newest(), "$size, the keyboard is gone")
            }
        }
    }

    /**
     * As in the app, where the log ends above the bar at the bottom of the window. A keyboard that slides away is lower than the
     * bar before it is gone, and only then the log has its room again, at a height that no longer changes.
     */
    @Test
    fun aLogThatFollowsHasItsRoomAgainWhenTheKeyboardHasSlidAway() = ScreenshotMatrix.render(
        ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK),
        content = {
            FakeInsets(keyboard = keyboard, bar = 32) {
                Column {
                    Box(Modifier.weight(1f)) { LogsScreen(following, {}, { true }) }
                    Spacer(Modifier.height(32.dp))
                }
            }
        },
    ) {
        for ((height, end) in listOf(0 to 768.dp - ListEndRoom, 400 to 392.dp, 200 to 592.dp, 20 to 760.dp, 0 to 768.dp - ListEndRoom)) {
            keyboard = height
            waitForIdle()
            assertEquals(end, newest(), "with a keyboard of $height dp")
        }
    }

    /** Who reads older lines keeps them when the keyboard opens, and can scroll to the newest one above it. */
    @Test
    fun aPausedLogStaysWhereItIsWhenTheKeyboardOpensAndScrollsToItsEnd() {
        val paused = following.copy(following = false)
        log(ScreenshotSize.COMPACT, { paused }) {
            val first = onNodeWithTag(logRowTag(rows.first().key))
            val before = first.assertIsDisplayed().getUnclippedBoundsInRoot()
            keyboard = 400
            waitForIdle()
            assertEquals(before, first.assertIsDisplayed().getUnclippedBoundsInRoot())
            assertEquals(460.dp, endOf(hasTestTag(LOG_LIST_TAG)).list)
            assertEquals(452.dp, newest())
            assertEquals(444.dp, onNodeWithTag(FOLLOW_PILL_TAG).assertIsDisplayed().getUnclippedBoundsInRoot().bottom)
        }
    }

    /** A filter that matches nothing: the way to clear it stands above the keyboard. */
    @Test
    fun theWayToClearAFilterStandsAboveTheKeyboard() {
        keyboard = 400
        log(ScreenshotSize.COMPACT, { LogSamples.filteredEmpty }) {
            val button = onNodeWithText("Clear the filter").assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(button.bottom < 460.dp, "it ends at ${button.bottom}")
        }
    }
}
