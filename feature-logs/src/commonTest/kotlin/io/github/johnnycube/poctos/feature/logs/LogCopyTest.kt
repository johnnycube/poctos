package io.github.johnnycube.poctos.feature.logs

import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.LogMarker
import kotlin.test.Test
import kotlin.test.assertEquals

class LogCopyTest {
    private fun line(key: Long, text: String) = LogRow.Line(key, LogLine(text))

    @Test
    fun theLinesShownAreCopiedOnePerRowWithoutTheAppsNotes() {
        val rows = listOf(line(0, "first"), LogRow.Marker(1, LogMarker.FollowedAgain), line(2, "second"))
        assertEquals(LogCopyText("first\nsecond", lines = 2, of = 2), LogCopy.of(rows))
    }

    @Test
    fun whatTheClipboardCannotHoldLeavesTheOldestLinesOut() {
        val rows = List(10) { line(it.toLong(), "line $it") }
        // "line 7\nline 8\nline 9" is 20 characters; the eighth line from the end would make it 27.
        assertEquals(LogCopyText("line 7\nline 8\nline 9", lines = 3, of = 10), LogCopy.of(rows, maxChars = 26))
    }

    @Test
    fun nothingFitsWhenTheNewestLineAloneIsTooLong() {
        assertEquals(LogCopyText("", lines = 0, of = 1), LogCopy.of(listOf(line(0, "x".repeat(30))), maxChars = 20))
    }

    /**
     * A carriage return, an escape or a newline inside a line could hide or run text when pasted into a terminal. They
     * go as in every copy of the app; a lone carriage return and a line break inside a line become a space.
     */
    @Test
    fun theControlCharactersATerminalActsOnStayOffTheClipboard() {
        val rows = listOf(line(0, "safe\rrm -rf ~\u001b[2K\tok\u009b1m"), line(1, "two\nlines"), line(2, "crlf\r\nend\r"))
        assertEquals("safe rm -rf ~[2K\tok1m\ntwo lines\ncrlf end ", LogCopy.of(rows).text)
        assertEquals("plain line", LogCopy.clean("plain line"))
    }
}
