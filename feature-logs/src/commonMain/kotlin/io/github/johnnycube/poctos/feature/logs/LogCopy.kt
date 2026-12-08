package io.github.johnnycube.poctos.feature.logs

/** What Copy puts on the clipboard: the text, and how many of the lines shown it holds. */
data class LogCopyText(val text: String, val lines: Int, val of: Int)

/**
 * The lines shown, one per row, for the clipboard. The app's notes stay out: they are not the node's words. Android
 * hands a clip to the clipboard service in one Binder transaction of at most about 1 MB, so the text is bounded by
 * [maxChars] (two bytes each in a Java string): the newest whole lines that fit, since the newest are what a copy of a
 * log is usually for. The screen says when it took fewer than it shows.
 */
object LogCopy {
    const val MAX_CHARS: Int = 200_000

    fun of(rows: List<LogRow>, maxChars: Int = MAX_CHARS): LogCopyText {
        val lines = rows.filterIsInstance<LogRow.Line>()
        var taken = 0
        var chars = 0
        for (row in lines.asReversed()) {
            val size = row.line.text.length + if (taken > 0) 1 else 0
            if (chars + size > maxChars) break
            chars += size
            taken++
        }
        val text = lines.takeLast(taken).joinToString("\n") { clean(it.line.text) }
        return LogCopyText(text, taken, lines.size)
    }

    /**
     * The line without control characters but the tab: a carriage return, an escape or a backspace pasted into a
     * terminal can hide or run what the reader did not see (paste-jacking). The screen shows them as escapes; the
     * clipboard gets nothing in their place.
     */
    fun clean(text: String): String =
        if (text.none(::isControl)) text else text.filterNot(::isControl)

    /** C0 but the tab, DEL and C1, by code: the characters themselves are not for the source. */
    private fun isControl(char: Char): Boolean = char != '\t' && (char.code < SPACE || char.code in DEL..LAST_C1)

    private const val SPACE = 0x20
    private const val DEL = 0x7F
    private const val LAST_C1 = 0x9F
}
