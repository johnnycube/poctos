package io.github.johnnycube.poctos.feature.logs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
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

    /**
     * A phone held sideways, whose keyboard leaves 108 dp (measured on an emulator): the field lay half under it, and the toggles and every line below. From
     * a font size of 1.15 on, header and log share one scroll in this window, and the log has the window's width; beside its machine
     * it has not. The newest line ends above the keyboard at every size, and a line of one row is whole up to 1.5. At 2.0 the
     * filter leaves less than a row: only the lower part of the line shows until the filter is scrolled away, see below.
     */
    @Test
    fun aPhoneHeldSidewaysShowsTheFilterTheTogglesAndALineAboveTheKeyboard() {
        val short = LogSamples.rows(Fixtures.serviceLog("kubelet", lines = 200) + "the newest line")
        val log = LogSamples.kubelet.copy(rows = short, bufferedLines = short.size)
        for ((width, scale) in listOf(483 to 1f, 483 to 1.15f, 779 to 1.15f, 779 to 1.3f, 779 to 1.5f, 779 to 2f)) {
            keyboard = 0
            ScreenshotMatrix.render(
                ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK),
                height = 335,
                width = width,
                fontScale = scale,
                windowed = true,
                content = { FakeInsets(keyboard = keyboard) { LogsScreen(log, {}, { true }) } },
            ) {
                val field = onNodeWithTag(LogsTags.FILTER)
                field.performSemanticsAction(SemanticsActions.RequestFocus)
                keyboard = 227
                waitForIdle()
                field.assertIsFocused()
                for (tag in listOf(LogsTags.FILTER, LogsTags.FOLLOW, LogsTags.WRAP, LogsTags.COPY)) {
                    val bounds = onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
                    assertTrue(bounds.top >= 0.dp && bounds.bottom <= 108.dp, "$tag at font size $scale: $bounds")
                }
                assertTrue(field.getUnclippedBoundsInRoot().width >= 140.dp, "room for what is typed")
                val top = onNodeWithTag(LOG_LIST_TAG).getUnclippedBoundsInRoot().top
                val line = onNodeWithTag(logRowTag(short.last().key))
                assertEquals(100.dp, newest(short), "the newest line at font size $scale")
                assertEquals(scale < 2f, line.getUnclippedBoundsInRoot().top >= top, "all of the line at font size $scale")
                keyboard = 0
                waitForIdle()
                field.assertIsFocused()
                onNodeWithTag(LogsTags.TITLE).assertIsDisplayed()
            }
        }
    }

    /** The largest text leaves no whole line beside the filter. A swipe takes the filter away, and the log keeps its end above the keyboard. */
    @Test
    fun atTwiceTheFontSizeASwipeMakesRoomForWholeLinesAboveTheKeyboard() {
        keyboard = 227
        ScreenshotMatrix.render(
            ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK),
            height = 335,
            width = 779,
            fontScale = 2f,
            windowed = true,
            content = { FakeInsets(keyboard = keyboard) { LogsScreen(following, {}, { true }) } },
        ) {
            assertEquals(100.dp, newest())
            onNodeWithTag(LOG_LIST_TAG).performTouchInput { swipe(Offset(200f, 18f), Offset(200f, -300f)) }
            waitForIdle()
            val log = onNodeWithTag(LOG_LIST_TAG).getUnclippedBoundsInRoot()
            assertEquals(0.dp to 108.dp, log.top to log.bottom, "the filter is gone, and the log has all of the height")
            assertEquals(100.dp, newest())
            assertTrue(onNodeWithTag(logRowTag(rows.last().key)).getUnclippedBoundsInRoot().top >= 0.dp, "all of the newest line")
        }
    }

    /** Beside the toggles in the largest text the filter is narrow. Its hint keeps to one row there, so the empty filter stays whole. */
    @Test
    fun theHintOfANarrowFilterKeepsToOneRowInTheLargestText() {
        keyboard = 227
        ScreenshotMatrix.render(
            ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK),
            height = 335,
            width = 640,
            fontScale = 2f,
            windowed = true,
            content = { FakeInsets(keyboard = keyboard) { LogsScreen(following, {}, { true }) } },
        ) {
            val field = onNodeWithTag(LogsTags.FILTER).assertIsDisplayed().getUnclippedBoundsInRoot()
            val follow = onNodeWithTag(LogsTags.FOLLOW).getUnclippedBoundsInRoot()
            assertTrue(field.right <= follow.left, "the toggles beside the filter: $field, $follow")
            assertTrue(field.bottom <= 108.dp, "the filter above the keyboard: $field")
            assertEquals(100.dp, newest())
        }
    }

    /** Where filter and toggles do not fit side by side, the filter keeps the width and stays whole. */
    @Test
    fun aNarrowLogOnAPhoneHeldSidewaysKeepsTheFilterOverTheToggles() {
        keyboard = 227
        ScreenshotMatrix.render(
            ScreenshotVariant(ScreenshotSize.MEDIUM, ScreenshotTheme.DARK),
            height = 335,
            width = 400,
            content = { FakeInsets(keyboard = keyboard) { LogsScreen(following, {}, { true }) } },
        ) {
            val field = onNodeWithTag(LogsTags.FILTER).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(field.bottom <= 108.dp && field.width > 300.dp, "$field")
            assertTrue(onNodeWithTag(LogsTags.FOLLOW).getUnclippedBoundsInRoot().bottom <= 108.dp)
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
