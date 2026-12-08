package io.github.johnnycube.poctos.domain.usecase.logs

import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.LogEntry
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogFollow
import io.github.johnnycube.poctos.domain.model.LogLimits
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.LogMarker
import io.github.johnnycube.poctos.domain.model.LogPhase
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeLogStream
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class FollowLogTest {
    private val sessions = FakeClusterSessions(script = DemoTalos::script)
    private val follow = FollowLog(sessions)
    private val cluster = DemoTalos.homelab.id
    private val worker = "10.20.0.21"
    private val kubelet = LogSource.Service("kubelet")

    private val session get() = sessions.session(cluster)
    private val stream: FakeLogStream get() = session.logStreams.last()

    /** Collects [flow] in the background; the list holds every snapshot so far. */
    private fun TestScope.collect(flow: Flow<LogFollow>): MutableList<LogFollow> {
        val seen = mutableListOf<LogFollow>()
        backgroundScope.launch { flow.collect { seen += it } }
        runCurrent()
        return seen
    }

    private fun LogFollow.texts(): List<String> = entries.filterIsInstance<LogEntry.Line>().map { it.line.text }

    @Test
    fun aServiceLogStartsWithItsTailAndFollowsNewLinesInBatches() = runTest {
        val seen = collect(follow(cluster, worker, kubelet))
        assertEquals(LogLimits.DEFAULT_TAIL_LINES, stream.tailLines)
        assertEquals(worker, stream.node)
        assertEquals(LogPhase.Following, seen.last().phase)
        assertEquals(Fixtures.serviceLog("kubelet"), seen.last().texts())

        val before = seen.size
        stream.line("one")
        stream.line("two")
        advanceTimeBy(FollowLog.BATCH)
        runCurrent()
        // Both lines in one snapshot, not one each.
        assertEquals(before + 1, seen.size)
        assertEquals(listOf("one", "two"), seen.last().texts().takeLast(2))
    }

    @Test
    fun theKernelLogStartsWithWhatItsBufferHolds() = runTest {
        val seen = collect(follow(cluster, worker, LogSource.Kernel))
        assertEquals(LogSource.Kernel, stream.source)
        assertEquals(Fixtures.kernelLog(), seen.last().texts())
    }

    @Test
    fun theBufferKeepsTheNewestLinesAndCountsWhatItDropped() = runTest {
        val seen = collect(follow(cluster, worker, kubelet, limits = LogLimits(maxLines = 10, maxChars = 10_000, tailLines = 40)))
        assertEquals(10, seen.last().entries.size)
        assertEquals(30, seen.last().dropped)
        assertEquals(Fixtures.serviceLog("kubelet").takeLast(10), seen.last().texts())
        assertEquals(39L, seen.last().entries.last().seq)
    }

    @Test
    fun theBufferIsAlsoBoundedByCharactersButKeepsTheNewestLine() = runTest {
        val seen = collect(follow(cluster, worker, kubelet, limits = LogLimits(maxLines = 100, maxChars = 50, tailLines = 0)))
        stream.line("a".repeat(30))
        stream.line("b".repeat(30))
        advanceTimeBy(FollowLog.BATCH)
        runCurrent()
        assertEquals(listOf("b".repeat(30)), seen.last().texts())
        assertEquals(30, seen.last().chars)
        stream.line("c".repeat(80))
        advanceTimeBy(FollowLog.BATCH)
        runCurrent()
        assertEquals(listOf("c".repeat(80)), seen.last().texts())
    }

    @Test
    fun linesTheGatewayDroppedAreMarkedWhereTheyWere() = runTest {
        val seen = collect(follow(cluster, worker, kubelet, limits = LogLimits(tailLines = 0)))
        stream.events.trySend(LogEvent.Line(LogLine("after the gap", skippedBefore = 12)))
        advanceTimeBy(FollowLog.BATCH)
        runCurrent()
        val (marker, line) = seen.last().entries
        assertEquals(LogMarker.Skipped(12), assertIs<LogEntry.Marker>(marker).marker)
        assertEquals("after the gap", assertIs<LogEntry.Line>(line).line.text)
    }

    @Test
    fun aStreamThatEndsEndsTheFollowAndKeepsItsLines() = runTest {
        val seen = collect(follow(cluster, worker, kubelet))
        stream.events.trySend(LogEvent.Ended)
        advanceTimeBy(FollowLog.BATCH)
        runCurrent()
        assertEquals(LogPhase.Ended, seen.last().phase)
        assertEquals(40, seen.last().texts().size)
    }

    @Test
    fun aStreamThatBreaksFailsTypedAfterItsLines() = runTest {
        val seen = collect(follow(cluster, worker, kubelet))
        stream.events.trySend(LogEvent.Failed(TalosFailure.Unreachable("connection reset")))
        advanceTimeBy(FollowLog.BATCH)
        runCurrent()
        assertEquals(LogPhase.Failed(TalosFailure.Unreachable("connection reset")), seen.last().phase)
        assertEquals(40, seen.last().texts().size)
    }

    @Test
    fun aLogTheNodeDoesNotKeepFailsWithTheServersWords() = runTest {
        val seen = collect(follow(cluster, worker, LogSource.Service("no-such-service")))
        val failure = assertIs<TalosFailure.Server>(assertIs<LogPhase.Failed>(seen.last().phase).failure)
        assertEquals("UNKNOWN", failure.status)
    }

    @Test
    fun aRefusedLogFailsAsRefused() = runTest {
        session.failures[TalosCall.LOG] = TalosFailure.PermissionDenied("not authorized")
        val seen = collect(follow(cluster, worker, kubelet))
        assertEquals(LogPhase.Failed(TalosFailure.PermissionDenied("not authorized")), seen.last().phase)
    }

    @Test
    fun aSessionThatCannotOpenFailsBeforeAnyCall() = runTest {
        val denied = TalosFailure.LocalNetworkDenied("10.20.0.21", LocalNetworkPermission.NOT_ASKED)
        sessions.failures[cluster] = denied
        val seen = collect(follow(cluster, worker, kubelet))
        assertEquals(LogPhase.Failed(denied), seen.last().phase)
        assertTrue(session.logStreams.isEmpty())
    }

    @Test
    fun aResumeKeepsTheLinesMarksTheGapAndAsksForNewLinesOnly() = runTest {
        val first = collect(follow(cluster, worker, kubelet))
        stream.events.trySend(LogEvent.Ended)
        advanceTimeBy(FollowLog.BATCH)
        runCurrent()
        val before = first.last()

        val seen = collect(follow(cluster, worker, kubelet, resume = before))
        assertEquals(0, stream.tailLines)
        stream.line("new")
        advanceTimeBy(FollowLog.BATCH)
        runCurrent()
        val entries = seen.last().entries
        assertEquals(before.entries, entries.take(before.entries.size))
        assertEquals(LogMarker.FollowedAgain, assertIs<LogEntry.Marker>(entries[before.entries.size]).marker)
        assertEquals("new", assertIs<LogEntry.Line>(entries.last()).line.text)
        assertEquals(before.entries.last().seq + 2, entries.last().seq)
    }

    @Test
    fun aResumeWithoutLinesStartsAgainWithTheTail() = runTest {
        val seen = collect(follow(cluster, worker, kubelet, resume = LogFollow(phase = LogPhase.Failed(TalosFailure.Timeout))))
        assertEquals(LogLimits.DEFAULT_TAIL_LINES, stream.tailLines)
        assertFalse(seen.last().entries.any { it is LogEntry.Marker })
    }

    /** The lock cancels the stream within its call, before the session closes, so the closed client fails nothing. */
    @Test
    fun aLockEndsTheStreamBeforeTheSessionClosesAndShowsNoFailure() = runTest {
        val seen = mutableListOf<LogFollow>()
        val run = launch { sessions.whileUnlocked { follow(cluster, worker, kubelet).collect { seen += it } } }
        runCurrent()
        val open = stream
        val closing = session
        sessions.disposeAll()
        runCurrent()
        assertTrue(open.cancelled)
        assertTrue(closing.closed)
        assertTrue(run.isCompleted)
        assertEquals(LogPhase.Following, seen.last().phase)
    }
}
