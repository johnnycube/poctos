package io.github.johnnycube.poctos.feature.logs

import androidx.compose.runtime.Immutable
import io.github.johnnycube.poctos.domain.model.LogLimits
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.LogMarker
import io.github.johnnycube.poctos.domain.model.LogPhase
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.navigation.Route

/** What the log viewer draws. Lines live in memory only; nothing of [rows] is ever saved. */
@Immutable
data class LogsState(
    val route: Route.Logs,
    val phase: LogPhase = LogPhase.Waiting,
    /** Lines and markers to draw: filtered, oldest first. */
    val rows: List<LogRow> = emptyList(),
    /** Lines in the buffer before the filter, to tell "nothing matches" from "nothing yet". */
    val bufferedLines: Int = 0,
    /** Lines the buffer let go of, oldest first. */
    val dropped: Long = 0,
    /** How many lines the buffer keeps, for the note about the dropped ones. */
    val maxLines: Int = LogLimits.DEFAULT_MAX_LINES,
    val filter: String = "",
    /** The newest line stays in view. False after the user scrolled back or paused. */
    val following: Boolean = true,
    /** Lines that arrived while paused, among [rows]. */
    val newLines: Int = 0,
    /** The user's choice. Null follows the window: on in compact, off in medium and expanded. */
    val wrap: Boolean? = null,
    /** The line in the sheet. A copy, so it stays readable when the ring lets go of it. */
    val selected: LogRow.Line? = null,
    /** What the last copy took, said once below the toolbar. */
    val copied: Copied? = null,
) {
    val lineRows: Int get() = rows.count { it is LogRow.Line }

    val content: LogsContent
        get() = when {
            bufferedLines > 0 -> if (lineRows > 0) LogsContent.LINES else LogsContent.FILTERED_EMPTY
            phase is LogPhase.Failed -> LogsContent.FAILED
            phase == LogPhase.Ended -> LogsContent.ENDED_EMPTY
            else -> LogsContent.WAITING
        }

    /** Why the stream stopped, while its lines stay readable above it: shown as a banner, with Follow again. */
    val stoppedWithLines: Boolean get() = bufferedLines > 0 && phase.stopped

    val failure: TalosFailure? get() = (phase as? LogPhase.Failed)?.failure

    /** The activity bar runs while the screen waits for the first line, and only then: a quiet log is not loading. */
    val opening: Boolean get() = content == LogsContent.WAITING && phase == LogPhase.Waiting
}

enum class LogsContent { LINES, FILTERED_EMPTY, WAITING, ENDED_EMPTY, FAILED }

/** One row of the log: a line of the node, or a note of the app. [key] is the buffer position. */
@Immutable
sealed interface LogRow {
    val key: Long

    data class Line(override val key: Long, val line: LogLine) : LogRow

    data class Marker(override val key: Long, val marker: LogMarker) : LogRow
}

/**
 * [lines] of the [of] lines shown went to the clipboard: the newest, when not all fit. [refused]: the platform did not
 * take them, and the clipboard is as it was.
 */
data class Copied(val lines: Int, val of: Int, val refused: Boolean = false)

sealed interface LogsIntent {
    data class FilterChanged(val text: String) : LogsIntent

    /** The user scrolled away from the newest line, or turned Follow off. */
    data object Pause : LogsIntent

    /** Back to the newest line: the button, the toolbar's Follow, or scrolling to the end. */
    data object Follow : LogsIntent

    /** [wrapping] is what the screen draws now, which follows the window until the user chooses. */
    data class ToggleWrap(val wrapping: Boolean) : LogsIntent

    /** The row itself: a line that is being read may have left the buffer already. */
    data class OpenLine(val row: LogRow.Line) : LogsIntent

    data object CloseLine : LogsIntent

    /** The screen put lines on the clipboard, or tried to ([refused]). */
    data class Copied(val lines: Int, val of: Int, val refused: Boolean = false) : LogsIntent

    data object CopiedSaid : LogsIntent

    /** Follow the log again after it ended or failed. */
    data object Retry : LogsIntent

    /** Asks for local network access in place, for a log that failed for the lack of it. */
    data object Resolve : LogsIntent
}
