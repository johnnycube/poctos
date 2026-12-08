package io.github.johnnycube.poctos.domain.status

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class NoLeaderWatchTest {
    private val time = TestTimeSource()

    @Test
    fun aPollWithoutALeaderStartsTheWatch() {
        val start = time.markNow()
        val watch = NoLeaderWatch().polled(noLeaderAnywhere = true, now = start)
        assertEquals(NoLeaderWatch(since = start), watch)
        assertFalse(watch.lasting)
    }

    /** Polls closer than [NoLeaderWatch.Lasts] are still one election, however many. */
    @Test
    fun quickPollsAreOneElection() {
        var watch = NoLeaderWatch().polled(true, time.markNow())
        repeat(3) {
            time += 3.seconds
            watch = watch.polled(true, time.markNow())
        }
        assertFalse(watch.lasting)
    }

    @Test
    fun noLeaderForTenSecondsLasts() {
        var watch = NoLeaderWatch().polled(true, time.markNow())
        time += NoLeaderWatch.Lasts
        watch = watch.polled(true, time.markNow())
        assertTrue(watch.lasting)
    }

    /** A poll that finds a leader, or a single fresh answer with one, ends it, lasting or not. */
    @Test
    fun aLeaderEndsIt() {
        val lasting = NoLeaderWatch(since = time.markNow(), lasting = true)
        time += 30.seconds
        assertEquals(NoLeaderWatch(), lasting.polled(noLeaderAnywhere = false, now = time.markNow()))
        assertEquals(NoLeaderWatch(), lasting.leaderSeen())
    }
}
