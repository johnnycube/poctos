package io.github.johnnycube.poctos.domain.model

// The logs of a machine (backlog P2-2): a system service's log or the kernel log, followed. Lines live in memory only:
// a log may hold a token or a password, so nothing of it is ever stored, saved or put on a route.

/** Which log of a machine. */
sealed interface LogSource {
    /** A system service's log (`talosctl logs <id>`), by the id the machine's services list shows: `kubelet`, `etcd`. */
    data class Service(val id: String) : LogSource

    /** The kernel's ring buffer (`talosctl dmesg`). */
    data object Kernel : LogSource
}

/**
 * One line of a log, without its line end. The text is what the node sent, not cleaned: a service may log escapes and
 * control characters, so it is drawn as untrusted text.
 */
data class LogLine(
    val text: String,
    /** The line was longer than the gateway passes on: [text] is its beginning. */
    val truncated: Boolean = false,
    /** Lines the gateway dropped right before this one because the app read slower than the node sent. */
    val skippedBefore: Int = 0,
)

/** What a log stream delivers: lines, then at most one end, [Ended] or [Failed]. A cancelled stream just stops. */
sealed interface LogEvent {
    data class Line(val line: LogLine) : LogEvent

    /** The node closed the stream without an error. A followed log has no end of its own, so this is a break too. */
    data object Ended : LogEvent

    data class Failed(val failure: TalosFailure) : LogEvent
}

/**
 * How much of a log the app keeps and asks for. Bounded twice, by lines and by characters, because a line may be up to
 * the gateway's cap long and the buffer lives on a phone's heap.
 */
data class LogLimits(
    /** The ring of a follow, in lines: the oldest go first. pock8s keeps the same number. */
    val maxLines: Int = DEFAULT_MAX_LINES,
    /** The ring in characters of text, about twice as many bytes on the heap. */
    val maxChars: Int = DEFAULT_MAX_CHARS,
    /** The last lines of a service log a new follow starts with. The kernel log starts with what its buffer holds. */
    val tailLines: Int = DEFAULT_TAIL_LINES,
) {
    init {
        require(maxLines > 0 && maxChars > 0 && tailLines >= 0) { "limits must be positive" }
    }

    companion object {
        const val DEFAULT_MAX_LINES: Int = 5_000
        const val DEFAULT_MAX_CHARS: Int = 2_000_000
        const val DEFAULT_TAIL_LINES: Int = 500
    }
}

/** Where a follow stands. */
sealed interface LogPhase {
    /** Asked, and no line yet. A node sends nothing until it has a line, so a quiet log and a slow node look alike. */
    data object Waiting : LogPhase

    /** Lines arrive. */
    data object Following : LogPhase

    /** The node ended the stream. The lines stay; following again is the user's choice. */
    data object Ended : LogPhase

    /** The stream could not be opened or broke. The lines read before stay. */
    data class Failed(val failure: TalosFailure) : LogPhase

    val stopped: Boolean get() = this is Ended || this is Failed
}

/** A note the app puts between the lines; never text of the log. */
sealed interface LogMarker {
    /** The gateway dropped [count] lines here, because the app read slower than the node sent. */
    data class Skipped(val count: Int) : LogMarker

    /**
     * The log is followed again after a stop: a lock, a retry, the screen coming back. Talos has no "since" and its
     * lines carry no id, so the new stream starts with new lines only: what the node wrote in between is not shown.
     */
    data object FollowedAgain : LogMarker
}

/** One row of a followed log. [seq] counts up across the whole follow, a retry and a resume included. */
sealed interface LogEntry {
    val seq: Long

    data class Line(override val seq: Long, val line: LogLine) : LogEntry

    data class Marker(override val seq: Long, val marker: LogMarker) : LogEntry
}

/** A snapshot of a follow: the bounded buffer, oldest first, and where the stream stands. */
data class LogFollow(
    val entries: List<LogEntry> = emptyList(),
    val phase: LogPhase = LogPhase.Waiting,
    /** Lines the ring let go of, oldest first, since the follow began. */
    val dropped: Long = 0,
    /** Characters of text in [entries]. */
    val chars: Int = 0,
) {
    val hasLines: Boolean get() = entries.any { it is LogEntry.Line }
}
