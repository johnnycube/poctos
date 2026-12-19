package io.github.johnnycube.poctos.feature.logs

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.KeyHost
import io.github.johnnycube.poctos.ui.keys.KeyPane
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.spoken.ANNOUNCEMENT_TAG
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.focusedControl
import io.github.johnnycube.poctos.ui.testing.press
import io.github.johnnycube.poctos.ui.testing.walkByTab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The log by keyboard alone, inside the shell's [KeyHost]. */
class LogKeysUiTest {
    private val keys = ScreenKeys()
    private var state by mutableStateOf(LogSamples.kubelet)
    private val intents = mutableListOf<LogsIntent>()
    private val list = LazyListState()

    /** As the ViewModel answers: a line opens and closes, follow pauses and goes on. */
    private fun onIntent(intent: LogsIntent) {
        intents += intent
        when (intent) {
            is LogsIntent.OpenLine -> state = state.copy(selected = intent.row)
            LogsIntent.CloseLine -> state = state.copy(selected = null)
            LogsIntent.Pause -> state = state.copy(following = false)
            LogsIntent.Follow -> state = state.copy(following = true)
            is LogsIntent.FilterChanged -> state = state.copy(filter = intent.text)
            else -> Unit
        }
    }

    @Composable
    private fun Logs() = KeyHost(keys) { KeyPane(0) { LogsScreen(state, ::onIntent, { true }, listState = list) } }

    private fun render(size: ScreenshotSize = ScreenshotSize.COMPACT, block: DesktopComposeUiTest.() -> Unit) =
        ScreenshotMatrix.render(ScreenshotVariant(size, ScreenshotTheme.DARK), content = { Logs() }, block = block)

    private val toolbar = listOf(LogsTags.FILTER, LogsTags.FOLLOW, LogsTags.WRAP, LogsTags.COPY)

    /** The log is one stop between the toolbar and the pill, at every width, whatever its length; both ways. */
    @Test
    fun theLogIsOneStop() {
        for (size in ScreenshotSize.entries) {
            state = LogSamples.kubelet
            render(size) {
                val order = walkByTab()
                assertEquals(toolbar, order.take(toolbar.size), "$size")
                assertTrue(order[toolbar.size].startsWith("log:"), "$size: $order")
                val after = order.drop(toolbar.size + 1)
                assertEquals(1, after.size, "$size: $order")
                assertTrue(after.none { it.startsWith("log:") }, "$size: $order")
                val back = walkByTab(back = true)
                assertEquals(1, back.count { it.startsWith("log:") }, "$size: $back")
            }
        }
    }

    /** Up and Down go from line to line, the focus pauses follow, and the focused line stays in view. */
    @Test
    fun theArrowKeysGoFromLineToLine() = render {
        repeat(toolbar.size + 1) { press(Key.Tab) }
        assertEquals(LogsIntent.Pause, intents.single())
        val first = focusedControl()!!
        press(Key.DirectionDown)
        val second = focusedControl()!!
        assertEquals(first.removePrefix("log:").toLong() + 1, second.removePrefix("log:").toLong())
        repeat(8) { press(Key.DirectionUp) }
        onNodeWithTag(focusedControl()!!).assertIsDisplayed()
        repeat(100) { press(Key.DirectionUp) }
        assertEquals(logRowTag(state.rows.first().key), focusedControl())
    }

    /** Enter opens the line; the sheet's Esc, which is also the whole list's only key then, gives the focus back to it. */
    @Test
    fun aLineOpensAndGivesTheFocusBack() = render {
        repeat(toolbar.size + 1) { press(Key.Tab) }
        press(Key.DirectionDown)
        val line = focusedControl()
        press(Key.Enter)
        onNodeWithTag(LINE_SHEET_TAG).assertExists()
        assertEquals(listOf(AppKey.BACK), keys.available)
        press(Key.Slash)
        assertTrue(intents.none { it is LogsIntent.FilterChanged })
        val order = walkByTab()
        assertEquals("Close", order.first())
        assertEquals("Copy line", order.last())
        press(Key.Escape)
        onNodeWithTag(LINE_SHEET_TAG).assertDoesNotExist()
        assertEquals(line, focusedControl())
    }

    /** `/` while the button that clears the filter has the focus: to the filter, and no character in it. */
    @Test
    fun slashOnTheClearButtonGoesToTheFilter() = render(ScreenshotSize.MEDIUM) {
        press(Key.Slash)
        onNodeWithTag(LogsTags.FILTER).performTextInput("kubelet")
        press(Key.Tab)
        assertEquals("Clear the filter", focusedControl())
        press(Key.Slash)
        assertEquals(LogsTags.FILTER, focusedControl())
        assertEquals("kubelet", state.filter)
    }

    /** A line that a screen reader is on holds the log still, as one with the keyboard's focus does. */
    @Test
    fun aLineBeingReadHoldsTheLog() = render {
        val line = state.rows.filterIsInstance<LogRow.Line>().last()
        runOnIdle { keys.memory.readerAt(logRowTag(line.key)) }
        waitForIdle()
        assertEquals(listOf<LogsIntent>(LogsIntent.Pause), intents)
        runOnIdle { keys.memory.readerAt(LogsTags.FOLLOW) }
        waitForIdle()
        assertEquals(1, intents.size)
    }

    /** Lets go of the [count] oldest rows, as a full buffer does when new lines come. */
    private fun DesktopComposeUiTest.dropOldest(count: Int) {
        runOnIdle { state = state.copy(rows = state.rows.drop(count), dropped = state.dropped + count) }
        waitForIdle()
    }

    /** A full buffer drops the line a screen reader is on: it stays, above the note, until the reader goes on. */
    @Test
    fun theLineBeingReadStaysWhenTheBufferLetsGoOfIt() = render {
        val lines = state.rows.filterIsInstance<LogRow.Line>()
        val read = logRowTag(lines[3].key)
        runOnIdle { state = state.copy(following = false) }
        onNodeWithTag(LOG_LIST_TAG).performScrollToIndex(0)
        runOnIdle { keys.memory.readerAt(read) }
        waitForIdle()
        repeat(3) {
            dropOldest(5)
            onNodeWithTag(read).assertIsDisplayed()
            onNodeWithTag(logRowTag(state.rows.first().key)).assertIsDisplayed()
        }
        runOnIdle { keys.memory.readerAt(logRowTag(state.rows.first().key)) }
        waitForIdle()
        onNodeWithTag(read).assertDoesNotExist()
    }

    /** The same for a keyboard: the focus stays on the line, opens it, and goes on from it. */
    @Test
    fun theFocusStaysOnALineTheBufferLetGoOf() = render {
        repeat(toolbar.size + 1) { press(Key.Tab) }
        val line = focusedControl()!!
        repeat(3) {
            dropOldest(state.rows.indexOfFirst { logRowTag(it.key) == line } + 2)
            assertEquals(line, focusedControl())
            onNodeWithTag(line).assertIsDisplayed()
        }
        press(Key.Enter)
        assertEquals(line, logRowTag(state.selected!!.key))
        press(Key.Escape)
        assertEquals(line, focusedControl())
        press(Key.DirectionDown)
        assertEquals(logRowTag(state.rows.first().key), focusedControl())
        onNodeWithTag(line).assertDoesNotExist()
    }

    /** A paused log of 400 lines, its first line at the top. */
    private fun DesktopComposeUiTest.longLog() {
        val line = state.rows.filterIsInstance<LogRow.Line>().first()
        runOnIdle { state = state.copy(rows = (1L..400L).map { line.copy(key = it) }, following = false) }
        scrollTo(1)
    }

    private fun DesktopComposeUiTest.scrollTo(key: Long) {
        runOnIdle { list.requestScrollToItem(key.toInt() - 1) }
        waitForIdle()
        assertEquals(key, topLine())
    }

    private fun topLine() = list.layoutInfo.visibleItemsInfo.first().key

    /** The reader read a line long ago and went on: the buffer lets go of it, and the log stays where the user stands. */
    @Test
    fun aLineTheReaderLeftMovesNothing() = render {
        longLog()
        runOnIdle { keys.memory.readerAt(logRowTag(4)) }
        waitForIdle()
        runOnIdle { keys.memory.readerAt(LogsTags.COPY) }
        scrollTo(200)
        dropOldest(10)
        assertEquals(200L, topLine())
        assertNothingIsHeld()
    }

    /** At the top of the list, where a line that is kept would stand: out of sight it would not be drawn either way. */
    private fun DesktopComposeUiTest.assertNothingIsHeld() {
        runOnIdle { list.requestScrollToItem(0) }
        waitForIdle()
        onNodeWithTag(logRowTag(4)).assertDoesNotExist()
        onNodeWithTag(logRowTag(state.rows.first().key)).assertIsDisplayed()
    }

    /** Follow lets go of the line: a pause much later does not bring it back, also when no event said where the reader went. */
    @Test
    fun followLetsGoOfTheLineThatWasRead() {
        for (next in listOf(LogsTags.FOLLOW, null)) {
            state = LogSamples.kubelet
            render {
                longLog()
                runOnIdle { keys.memory.readerAt(logRowTag(4)) }
                waitForIdle()
                runOnIdle {
                    if (next != null) keys.memory.readerAt(next)
                    state = state.copy(following = true)
                }
                waitForIdle()
                dropOldest(50)
                runOnIdle { state = state.copy(following = false) }
                waitForIdle()
                assertTrue(list.firstVisibleItemIndex > 100, "$next: ${topLine()}")
                assertNothingIsHeld()
            }
        }
    }

    /** The wheel went on from the line with the focus: the buffer lets go of it, the focus stays on it, and the log where it is. */
    @Test
    fun theFocusOutOfSightMovesNothing() = render {
        longLog()
        repeat(toolbar.size + 1) { press(Key.Tab) }
        assertEquals(logRowTag(1), focusedControl())
        scrollTo(200)
        repeat(3) {
            dropOldest(10)
            assertEquals(200L, topLine())
            assertEquals(logRowTag(1), focusedControl())
        }
    }

    /** The same for a screen reader, which Android leaves on a line that scrolled away. */
    @Test
    fun theReadersLineOutOfSightMovesNothing() = render {
        longLog()
        runOnIdle { keys.memory.readerAt(logRowTag(4)) }
        scrollTo(200)
        dropOldest(10)
        assertEquals(200L, topLine())
    }

    /** What the filter left is said once the typing rested, not at each letter, and not when lines arrive. */
    @Test
    fun theFiltersResultIsSaidOnce() = render {
        mainClock.autoAdvance = false
        fun said() = onAllNodesWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNodes().size
        onNodeWithTag(LogsTags.FILTER).performTextInput("ku")
        mainClock.advanceTimeBy(600)
        onNodeWithTag(LogsTags.FILTER).performTextInput("be")
        mainClock.advanceTimeBy(600)
        assertEquals(0, said())
        mainClock.advanceTimeBy(700)
        assertEquals(1, said())
        mainClock.advanceTimeBy(10_000)
        assertEquals(0, said())
        runOnIdle { state = state.copy(rows = state.rows.dropLast(1)) }
        mainClock.advanceTimeBy(3_000)
        assertEquals(0, said())
    }

    /**
     * `/` goes to the filter and leaves no character in it; clearing the filter keeps the focus there. That the field keeps
     * its characters from then on is tested on Android's own key events (ShortcutOverviewTest).
     */
    @Test
    fun slashGoesToTheFilter() = render(ScreenshotSize.MEDIUM) {
        assertEquals(listOf(AppKey.FILTER), keys.available)
        press(Key.Slash)
        assertEquals(LogsTags.FILTER, focusedControl())
        assertEquals("", state.filter)
        onNodeWithTag(LogsTags.FILTER).performTextInput("kubelet")
        press(Key.Tab)
        assertEquals("Clear the filter", focusedControl())
        press(Key.Enter)
        assertEquals("", state.filter)
        assertEquals(LogsTags.FILTER, focusedControl())
    }
}
