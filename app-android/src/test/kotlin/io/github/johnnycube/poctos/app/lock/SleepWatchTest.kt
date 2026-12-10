package io.github.johnnycube.poctos.app.lock

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Test

class SleepWatchTest {
    private val clocks = FakeDeviceClocks()
    private val watch = SleepWatch(clocks)

    @Test
    fun `a device that stayed awake did not sleep, however long the app was away`() {
        watch.markAway()
        clocks.awake(10.minutes)
        assertFalse(watch.sleptSinceAway())
    }

    @Test
    fun `a device that suspended while the app was away slept`() {
        watch.markAway()
        clocks.awake(2.seconds)
        clocks.asleep(5.seconds)
        clocks.awake(1.seconds)
        assertTrue(watch.sleptSinceAway())
    }

    @Test
    fun `the reads of the two clocks may differ by less than the tolerance without a sleep`() {
        watch.markAway()
        clocks.asleep(SleepWatch.TOLERANCE_MILLIS.milliseconds - 1.milliseconds)
        assertFalse(watch.sleptSinceAway(), "below the tolerance")
        watch.markAway()
        clocks.asleep(SleepWatch.TOLERANCE_MILLIS.milliseconds)
        assertTrue(watch.sleptSinceAway(), "at the tolerance")
    }

    @Test
    fun `without a mark, as in a new process, nothing slept, and a mark counts once`() {
        clocks.asleep(1.minutes)
        assertFalse(watch.sleptSinceAway(), "no mark")
        watch.markAway()
        clocks.asleep(1.minutes)
        assertTrue(watch.sleptSinceAway(), "first return")
        assertFalse(watch.sleptSinceAway(), "the mark is spent")
    }
}
