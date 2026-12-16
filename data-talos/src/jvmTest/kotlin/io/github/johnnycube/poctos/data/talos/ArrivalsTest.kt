package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.taloskmp.client.LogLine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** "Nothing arrived" may only be said by a log that was open all the time: the live test rests on it. */
@OptIn(ExperimentalCoroutinesApi::class)
class ArrivalsTest {
    private fun line(method: String, node: String) =
        LogLine("OK [/machine.MachineService/$method] 1ms unary Success (:authority=127.0.0.1:1;node=$node;peer=1)")

    /** apid with a log that opens [after] its follower asked for it, and holds nothing from before: `tailLines = 0`. */
    private class Apid(private val after: Duration = Duration.ZERO) {
        private var open: Channel<LogLine>? = null

        val log: Flow<LogLine> = flow {
            delay(after)
            emitAll(Channel<LogLine>(Channel.UNLIMITED).also { open = it }.receiveAsFlow())
        }

        fun takes(line: LogLine) {
            open?.trySend(line)
        }

        fun ends() {
            open?.close()
        }
    }

    private suspend fun TestScope.arrivals(apid: Apid, end: () -> Unit = {}) =
        Arrivals.open(apid.log, backgroundScope, call = { apid.takes(line("Version", "127.0.0.1")) }, end = end)

    @Test
    fun theWritesOfTheLogAreSeenWithTheirNode() = runTest {
        val apid = Apid()
        val arrivals = arrivals(apid)
        assertEquals(emptyList(), arrivals.all())
        apid.takes(line("Reboot", "10.0.3.3"))
        apid.takes(line("MachineStatus", "10.0.3.3"))
        apid.takes(line("Shutdown", "10.0.3.2"))
        assertEquals(listOf(MachineActionKind.REBOOT to "10.0.3.3", MachineActionKind.SHUTDOWN to "10.0.3.2"), arrivals.all())
    }

    /** Nobody can send before the log is open, since the test has no [Arrivals] until then. */
    @Test
    fun theLogIsOpenBeforeATestCanSend() = runTest {
        val apid = Apid(after = 5.seconds)
        val arrivals = async { arrivals(apid) }
        advanceTimeBy(4.seconds)
        apid.takes(line("Reboot", "10.0.3.3"))
        assertFalse(arrivals.isCompleted, "a write now would be missed")
        advanceTimeBy(4.seconds)
        assertTrue(arrivals.isCompleted)
        apid.takes(line("Shutdown", "10.0.3.3"))
        assertEquals(listOf(MachineActionKind.SHUTDOWN to "10.0.3.3"), arrivals.await().all())
    }

    @Test
    fun aLogThatNeverOpensEndsOrLosesLinesIsNoNothingArrived() = runTest {
        var ended = false
        assertFailsWith<IllegalStateException> { arrivals(Apid(after = 60.seconds)) { ended = true } }
        assertTrue(ended, "the connection is closed")

        val stopped = Apid()
        val first = arrivals(stopped)
        stopped.ends()
        assertFailsWith<IllegalStateException> { first.all() }

        val lossy = Apid()
        val second = arrivals(lossy)
        lossy.takes(LogLine("a line", skippedBefore = 3))
        assertFailsWith<IllegalStateException> { second.all() }
    }
}
