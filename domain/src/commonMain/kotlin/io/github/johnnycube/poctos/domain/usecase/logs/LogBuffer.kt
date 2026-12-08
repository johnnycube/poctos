package io.github.johnnycube.poctos.domain.usecase.logs

import io.github.johnnycube.poctos.domain.model.LogEntry
import io.github.johnnycube.poctos.domain.model.LogFollow
import io.github.johnnycube.poctos.domain.model.LogLimits
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.LogMarker
import io.github.johnnycube.poctos.domain.model.LogPhase

/**
 * The ring of a follow: at most [LogLimits.maxLines] lines and [LogLimits.maxChars] characters of text, the oldest
 * dropped first and counted. Markers count as one line and no text. The newest line always stays, even alone over
 * the character bound, so a long last line is never lost. Sequence numbers go on across a resume, so a row key or the
 * "new lines" anchor of a pause still names the same entry afterwards.
 */
internal class LogBuffer(private val limits: LogLimits, seed: LogFollow? = null) {
    private val entries = ArrayDeque<LogEntry>()
    private var nextSeq: Long = (seed?.entries?.lastOrNull()?.seq ?: -1L) + 1
    private var chars = 0

    var dropped: Long = seed?.dropped ?: 0
        private set

    init {
        seed?.entries?.forEach(::add)
    }

    val hasLines: Boolean get() = entries.any { it is LogEntry.Line }

    fun line(line: LogLine) {
        if (line.skippedBefore > 0) marker(LogMarker.Skipped(line.skippedBefore))
        add(LogEntry.Line(nextSeq++, line))
    }

    fun marker(marker: LogMarker) = add(LogEntry.Marker(nextSeq++, marker))

    fun snapshot(phase: LogPhase): LogFollow = LogFollow(entries.toList(), phase, dropped, chars)

    private fun add(entry: LogEntry) {
        entries.addLast(entry)
        chars += entry.chars
        while (entries.size > 1 && (entries.size > limits.maxLines || chars > limits.maxChars)) {
            val oldest = entries.removeFirst()
            chars -= oldest.chars
            if (oldest is LogEntry.Line) dropped++
        }
    }

    private val LogEntry.chars: Int get() = (this as? LogEntry.Line)?.line?.text?.length ?: 0
}
