package io.github.johnnycube.poctos.ui.activity

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The no-flash rule with a fake clock: show after 400 ms of activity, stay at least 500 ms. */
class ActivityGateTest {
    private val gate = ActivityGate(ActivityTiming.Default)

    /** Runs [script] of (time, active) events and returns the visibility after each, waking at every deadline in between. */
    private fun run(vararg script: Pair<Long, Boolean>, until: Long = script.last().first): List<Pair<Long, Boolean>> {
        var phase: ActivityPhase = ActivityPhase.Idle
        var active = false
        val seen = mutableListOf<Pair<Long, Boolean>>()
        val events = script.toMutableList()
        var now = 0L
        while (now <= until) {
            val wake = gate.wakeAt(phase)
            val nextEvent = events.firstOrNull()?.first
            now = listOfNotNull(wake, nextEvent).minOrNull() ?: break
            if (now > until) break
            if (nextEvent == now) active = events.removeAt(0).second
            val before = phase.visible
            phase = gate.next(phase, active, now)
            if (phase.visible != before || phase.visible) seen += now to phase.visible
        }
        return seen
    }

    @Test
    fun aFastAnswerShowsNothing() {
        val seen = run(0L to true, 250L to false, until = 2_000)
        assertTrue(seen.none { it.second }, "visible at ${seen.filter { it.second }}")
    }

    @Test
    fun anAnswerJustBeforeTheDelayShowsNothing() {
        val seen = run(0L to true, 399L to false, until = 2_000)
        assertTrue(seen.none { it.second })
    }

    @Test
    fun aSlowAnswerShowsAfterTheDelay() {
        var phase: ActivityPhase = gate.next(ActivityPhase.Idle, active = true, now = 1_000)
        assertFalse(phase.visible)
        assertEquals(1_400L, gate.wakeAt(phase))
        phase = gate.next(phase, active = true, now = 1_399)
        assertFalse(phase.visible)
        phase = gate.next(phase, active = true, now = 1_400)
        assertTrue(phase.visible)
        assertNull(gate.wakeAt(phase), "a long wait needs no timer while it lasts")
    }

    @Test
    fun onceShownItStaysForTheMinimumEvenIfTheAnswerArrivesRightAfter() {
        val seen = run(0L to true, 450L to false, until = 2_000)
        // Shown at 400, the answer at 450, held until 900, gone after.
        assertEquals(listOf(400L to true, 450L to true, 900L to false), seen)
    }

    @Test
    fun aLateFrameDoesNotShortenTheMinimum() {
        var phase: ActivityPhase = gate.next(ActivityPhase.Idle, active = true, now = 0)
        // The first frame after the deadline comes 100 ms late, for example after a stall.
        phase = gate.next(phase, active = true, now = 500)
        assertEquals(ActivityPhase.Shown(500), phase)
        phase = gate.next(phase, active = false, now = 510)
        assertEquals(1_000L, gate.wakeAt(phase))
    }

    @Test
    fun aLongWaitHidesAtOnceWhenItEnds() {
        val seen = run(0L to true, 3_000L to false, until = 5_000)
        assertEquals(listOf(400L to true, 3_000L to false), seen)
    }

    @Test
    fun activityThatReturnsWhileHeldContinuesWithoutANewDelay() {
        var phase: ActivityPhase = ActivityPhase.Shown(since = 0)
        phase = gate.next(phase, active = false, now = 100)
        assertTrue(phase.visible)
        phase = gate.next(phase, active = true, now = 200)
        assertEquals(ActivityPhase.Shown(0), phase)
        // It ended long after the minimum: hidden at once.
        phase = gate.next(phase, active = false, now = 2_000)
        assertFalse(phase.visible)
    }

    @Test
    fun activityThatStopsAndRestartsBeforeTheDelayStartsAgain() {
        val seen = run(0L to true, 300L to false, 350L to true, until = 1_000)
        // The second wait starts at 350, so it shows at 750, not at 400.
        assertEquals(750L to true, seen.first { it.second })
    }

    @Test
    fun stillTimingFollowsTheActivityExactly() {
        val still = ActivityGate(ActivityTiming.Still)
        var phase: ActivityPhase = still.next(ActivityPhase.Idle, active = true, now = 0)
        assertTrue(phase.visible)
        phase = still.next(phase, active = false, now = 0)
        assertFalse(phase.visible)
        assertTrue(ActivityTiming.Still.immediate)
        assertFalse(ActivityTiming.Default.immediate)
    }
}
