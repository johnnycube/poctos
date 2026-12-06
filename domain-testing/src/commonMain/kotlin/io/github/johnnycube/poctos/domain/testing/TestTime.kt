package io.github.johnnycube.poctos.domain.testing

import kotlin.time.Clock
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource

/**
 * Wall clock and monotonic time source in one, moved together by [advanceBy]. [jumpWallClock] moves only the wall
 * clock, which is how tests prove that durations do not follow a changed system time.
 */
class TestTime(start: Instant = Instant.parse("2026-12-05T10:00:00Z")) : Clock, TimeSource.WithComparableMarks {
    private val monotonic = TestTimeSource()

    var wall: Instant = start
        private set

    override fun now(): Instant = wall

    override fun markNow(): ComparableTimeMark = monotonic.markNow()

    fun advanceBy(duration: Duration) {
        monotonic += duration
        wall += duration
    }

    fun jumpWallClock(to: Instant) {
        wall = to
    }
}
