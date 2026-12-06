package io.github.johnnycube.poctos.ui.activity

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every frame the bar can show, the pinned one and the static one, as values. */
class ActivityFramesTest {
    private fun width(segment: ClosedFloatingPointRange<Float>) =
        segment.endInclusive.coerceIn(0f, 1f) - segment.start.coerceIn(0f, 1f)

    @Test
    fun theStillFrameShowsAClearlyVisibleSegmentAwayFromBothEdges() {
        val segment = ActivityFrames.barSegment(ActivityFrames.STILL_FRAME)
        assertTrue(width(segment) > 0.3f, "segment $segment")
        assertTrue(segment.start > 0.05f && segment.endInclusive < 0.95f, "segment $segment")
    }

    @Test
    fun theSegmentSweepsFromLeftToRightOncePerPeriod() {
        val frames = (0 until 100).map { ActivityFrames.barSegment(it / 100f) }
        frames.zipWithNext().forEach { (a, b) ->
            assertTrue(b.start >= a.start && b.endInclusive >= a.endInclusive, "moves backwards between $a and $b")
        }
        assertEquals(0f, frames.first().start)
        assertTrue(frames.last().start > 0.95f, "leaves at the right edge: ${frames.last()}")
        assertEquals(ActivityFrames.barSegment(0.25f), ActivityFrames.barSegment(1.25f))
    }

    @Test
    fun theSegmentIsVisibleForMostOfThePeriod() {
        val visible = (0 until 100).count { width(ActivityFrames.barSegment(it / 100f)) > 0.05f }
        assertTrue(visible >= 90, "visible in $visible of 100 frames")
    }

    @Test
    fun theSegmentNeverFillsTheBar() {
        val longest = (0 until 100).maxOf { width(ActivityFrames.barSegment(it / 100f)) }
        assertTrue(longest < 0.6f, "longest $longest")
    }

    @Test
    fun theStaticBarIsCentredSoItCannotBeReadAsAPercentage() {
        val segment = ActivityFrames.STATIC_BAR
        assertEquals(0.5f, (segment.start + segment.endInclusive) / 2, 0.001f)
        assertTrue(width(segment) >= 0.3f)
    }

    @Test
    fun theSpinnerTurnsOncePerPeriod() {
        assertEquals(-90f, ActivityFrames.spinnerStart(0f))
        assertEquals(90f, ActivityFrames.spinnerStart(0.5f))
        assertTrue(ActivityFrames.SPINNER_SWEEP in 180f..300f)
    }
}
