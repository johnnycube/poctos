package io.github.johnnycube.poctos.feature.logs

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogLimits
import io.github.johnnycube.poctos.domain.model.LogMarker
import io.github.johnnycube.poctos.domain.model.LogPhase
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.FakeLogStream
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.domain.usecase.cluster.RequestLocalNetworkAccess
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.logs.FollowLog
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LogsViewModelTest {
    private val sessions = FakeClusterSessions(script = DemoTalos::script)
    private val network = FakeLocalNetworkAccess(permission = LocalNetworkPermission.NOT_ASKED)
    private val useCases = LogsUseCases(
        FollowLog(sessions),
        ObserveReloads(sessions),
        RequestLocalNetworkAccess(network, sessions),
        WhileUnlocked(sessions),
    )
    private val machine = Route.Machine(DemoTalos.homelab.id, "10.20.0.22", "talos-worker-2", controlPlane = false)
    private val kubelet = Route.Logs.of(machine, LogSource.Service("kubelet"))
    private val stack = MutableStateFlow(DrillStack(Route.Members(DemoTalos.homelab.id)).push(machine).push(kubelet))

    private val session get() = sessions.session(DemoTalos.homelab.id)
    private val stream: FakeLogStream get() = session.logStreams.last()

    private class Shown(val viewModel: LogsViewModel, val screen: Job) {
        val state: LogsState get() = viewModel.state.value
    }

    /** A ViewModel whose state a screen collects, as `collectAsStateWithLifecycle` does while it is shown. */
    private fun TestScope.shown(
        route: Route.Logs = kubelet,
        savedState: SavedStateHandle = SavedStateHandle(),
        limits: LogLimits = LogLimits(),
    ): Shown {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        if (route !in stack.value.routes) stack.value = stack.value.replaceTop(route)
        val viewModel = LogsViewModel(route, useCases, stack, savedState, limits, dispatcher, CoroutineScope(dispatcher))
        val screen = backgroundScope.launch(dispatcher) { viewModel.state.collect {} }
        runCurrent()
        return Shown(viewModel, screen)
    }

    private fun TestScope.nextBatch() {
        advanceTimeBy(FollowLog.BATCH)
        runCurrent()
    }

    private fun LogsState.texts(): List<String> = rows.filterIsInstance<LogRow.Line>().map { it.line.text }

    @Test
    fun theLogOfTheServiceOnTheRoutesNodeIsFollowed() = runTest {
        val logs = shown()
        assertEquals("10.20.0.22", stream.node)
        assertEquals(LogSource.Service("kubelet"), stream.source)
        assertEquals(LogPhase.Following, logs.state.phase)
        assertEquals(Fixtures.serviceLog("kubelet"), logs.state.texts())
        assertEquals(LogsContent.LINES, logs.state.content)

        stream.line("I1208 09:20:00 a new line")
        nextBatch()
        assertEquals("I1208 09:20:00 a new line", logs.state.texts().last())
    }

    @Test
    fun theKernelLogIsFollowedToo() = runTest {
        val logs = shown(Route.Logs.of(machine, LogSource.Kernel))
        assertEquals(LogSource.Kernel, stream.source)
        assertEquals(Fixtures.kernelLog(), logs.state.texts())
    }

    @Test
    fun theFilterKeepsMatchingLinesWhateverTheirCaseAndIsSaved() = runTest {
        val savedState = SavedStateHandle()
        val logs = shown(savedState = savedState)
        logs.viewModel.onIntent(LogsIntent.FilterChanged("error UPDATING"))
        assertEquals(10, logs.state.texts().size)
        assertTrue(logs.state.texts().all { "Error updating" in it })
        assertEquals(40, logs.state.bufferedLines)
        assertEquals("error UPDATING", savedState["logs.filter"])

        logs.viewModel.onIntent(LogsIntent.FilterChanged("no such text"))
        assertEquals(LogsContent.FILTERED_EMPTY, logs.state.content)
    }

    @Test
    fun aPauseCountsTheNewLinesAndFollowEndsIt() = runTest {
        val savedState = SavedStateHandle()
        val logs = shown(savedState = savedState)
        logs.viewModel.onIntent(LogsIntent.Pause)
        assertFalse(logs.state.following)
        assertEquals(false, savedState["logs.follow"])
        stream.line("one")
        stream.line("two")
        nextBatch()
        assertEquals(2, logs.state.newLines)
        // The lines are there to scroll to; only the view stays where the user is.
        assertEquals(listOf("one", "two"), logs.state.texts().takeLast(2))

        logs.viewModel.onIntent(LogsIntent.Follow)
        assertTrue(logs.state.following)
        assertEquals(0, logs.state.newLines)
    }

    @Test
    fun theBufferIsBoundedAndSaysWhatItLetGo() = runTest {
        val logs = shown(limits = LogLimits(maxLines = 10, tailLines = 40))
        assertEquals(10, logs.state.rows.size)
        assertEquals(30, logs.state.dropped)
        assertEquals(10, logs.state.maxLines)
    }

    @Test
    fun aStreamThatEndsKeepsItsLinesAndFollowAgainAsksForNewLinesOnly() = runTest {
        val logs = shown()
        stream.events.trySend(LogEvent.Ended)
        nextBatch()
        assertEquals(LogPhase.Ended, logs.state.phase)
        assertTrue(logs.state.stoppedWithLines)

        logs.viewModel.onIntent(LogsIntent.Retry)
        runCurrent()
        assertEquals(2, session.logStreams.size)
        assertEquals(0, stream.tailLines)
        assertEquals(LogMarker.FollowedAgain, assertIs<LogRow.Marker>(logs.state.rows.last()).marker)
        assertFalse(logs.state.stoppedWithLines)
    }

    @Test
    fun aLogThatCannotBeReadFailsInPlaceAndRetryAsksAgain() = runTest {
        session.failures[TalosCall.LOG] = TalosFailure.Unreachable("connection refused")
        val logs = shown()
        assertEquals(LogsContent.FAILED, logs.state.content)
        assertEquals(TalosFailure.Unreachable("connection refused"), logs.state.failure)

        session.failures.remove(TalosCall.LOG)
        logs.viewModel.onIntent(LogsIntent.Retry)
        runCurrent()
        assertEquals(LogsContent.LINES, logs.state.content)
        assertEquals(LogLimits.DEFAULT_TAIL_LINES, stream.tailLines)
    }

    @Test
    fun theOpeningWaitIsAnActivityButAQuietLogIsNot() = runTest {
        val quiet = Route.Logs.of(machine, LogSource.Service("udevd"))
        val node = session.machines.getValue("10.20.0.22")
        session.machines["10.20.0.22"] = node.copy(logs = node.logs + (quiet.source to emptyList()))
        val logs = shown(quiet)
        assertEquals(LogsContent.WAITING, logs.state.content)
        assertTrue(logs.state.opening)
        stream.line("first")
        nextBatch()
        assertFalse(logs.state.opening)
    }

    /**
     * The lock cancels the stream within its call, before the session closes: no failure of the closed client reaches
     * the screen, and the unlock follows again from the lines it had.
     */
    @Test
    fun aLockEndsTheStreamWithoutAFailureAndTheUnlockFollowsAgain() = runTest {
        val logs = shown()
        val first = stream
        sessions.disposeAll()
        runCurrent()
        assertTrue(first.cancelled)
        assertNull(logs.state.failure)
        assertEquals(40, logs.state.bufferedLines)

        sessions.resume()
        runCurrent()
        assertEquals(0, stream.tailLines)
        assertEquals(LogMarker.FollowedAgain, assertIs<LogRow.Marker>(logs.state.rows.last()).marker)
        assertNull(logs.state.failure)
    }

    @Test
    fun whileLockedNothingIsAsked() = runTest {
        sessions.disposeAll()
        val logs = shown()
        assertTrue(session.logStreams.isEmpty())
        assertEquals(LogsContent.WAITING, logs.state.content)
        sessions.resume()
        runCurrent()
        assertEquals(LogsContent.LINES, logs.state.content)
    }

    /** The ViewModel outlives the screen: leaving it ends the stream after a few seconds, coming back follows again. */
    @Test
    fun leavingTheScreenEndsTheStreamAndComingBackFollowsAgain() = runTest {
        val logs = shown()
        val first = stream
        logs.screen.cancel()
        advanceTimeBy(4_000)
        runCurrent()
        assertFalse(first.cancelled, "a rotation keeps the stream")
        advanceTimeBy(2_000)
        runCurrent()
        assertTrue(first.cancelled)

        val again = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { logs.viewModel.state.collect {} }
        runCurrent()
        assertEquals(2, session.logStreams.size)
        assertEquals(LogMarker.FollowedAgain, assertIs<LogRow.Marker>(logs.state.rows.last()).marker)
        again.cancel()
    }

    /** The ViewModel outlives its route: once the log is closed, nothing of it is kept, and opening it again starts anew. */
    @Test
    fun aClosedLogIsForgotten() = runTest {
        val savedState = SavedStateHandle()
        val logs = shown(savedState = savedState)
        logs.viewModel.onIntent(LogsIntent.FilterChanged("kube"))
        logs.viewModel.onIntent(LogsIntent.Pause)
        stack.value = stack.value.pop()
        logs.screen.cancel()
        advanceTimeBy(6_000)
        runCurrent()
        assertTrue(stream.cancelled)
        assertEquals(0, logs.viewModel.state.value.bufferedLines)
        assertEquals("", savedState["logs.filter"])

        stack.value = stack.value.push(kubelet)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { logs.viewModel.state.collect {} }
        runCurrent()
        assertEquals(LogLimits.DEFAULT_TAIL_LINES, stream.tailLines)
        assertTrue(logs.state.following)
        assertEquals("", logs.state.filter)
        assertTrue(logs.state.rows.none { it is LogRow.Marker })
    }

    /**
     * Closed while shown, the stream ends at once, not after the screen's grace: a line the node writes after the close
     * is never kept, and opening the same log again starts with a new tail.
     */
    @Test
    fun aLogClosedWhileShownKeepsNothingWrittenAfter() = runTest {
        val logs = shown()
        val first = stream
        stack.value = stack.value.pop()
        runCurrent()
        assertTrue(first.cancelled, "the stream ends with the route")
        assertEquals(0, logs.state.bufferedLines)
        first.line("SECRET after close")
        advanceTimeBy(FollowLog.BATCH)
        runCurrent()
        logs.screen.cancel()
        advanceTimeBy(6_000)
        runCurrent()

        stack.value = stack.value.push(kubelet)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { logs.viewModel.state.collect {} }
        runCurrent()
        assertTrue(logs.state.texts().none { "SECRET" in it })
        assertEquals(LogLimits.DEFAULT_TAIL_LINES, stream.tailLines)
        assertTrue(logs.state.rows.none { it is LogRow.Marker })
    }

    @Test
    fun anOpenLineStaysWhenTheBufferLetsGoOfIt() = runTest {
        val logs = shown(limits = LogLimits(maxLines = 5, tailLines = 5))
        val first = logs.state.rows.first() as LogRow.Line
        logs.viewModel.onIntent(LogsIntent.OpenLine(first))
        repeat(10) { stream.line("more $it") }
        nextBatch()
        assertFalse(logs.state.rows.any { it.key == first.key })
        assertEquals(first, logs.state.selected)
        logs.viewModel.onIntent(LogsIntent.CloseLine)
        assertNull(logs.state.selected)
    }

    /** What the user chose survives process death; no line of the log is ever saved. */
    @Test
    fun theChoicesAreSavedAndNothingOfTheLog() = runTest {
        val savedState = SavedStateHandle()
        val logs = shown(savedState = savedState)
        logs.viewModel.onIntent(LogsIntent.FilterChanged("kube"))
        logs.viewModel.onIntent(LogsIntent.ToggleWrap(wrapping = true))
        logs.viewModel.onIntent(LogsIntent.Pause)
        logs.viewModel.onIntent(LogsIntent.OpenLine(logs.state.rows.first() as LogRow.Line))
        logs.viewModel.onIntent(LogsIntent.Copied(3, 3))
        assertEquals(setOf("logs.filter", "logs.follow", "logs.wrap"), savedState.keys())
        val lines = Fixtures.serviceLog("kubelet")
        assertTrue(savedState.keys().map { savedState.get<Any>(it).toString() }.none { value -> lines.any { it in value } })

        val restored = shown(savedState = savedState)
        assertEquals("kube", restored.state.filter)
        assertEquals(false, restored.state.wrap)
        assertFalse(restored.state.following)
        assertNull(restored.state.selected)
    }

    /** The line at the top lasts as the lines do: past a lock, and not past the log's end. */
    @Test
    fun thePlaceGoesWithTheLog() = runTest {
        val logs = shown()
        logs.viewModel.place.key = 12
        logs.screen.cancel()
        advanceTimeBy(60_000)
        assertEquals(12, logs.viewModel.place.key)
        stack.value = DrillStack(Route.Members(DemoTalos.homelab.id))
        runCurrent()
        assertNull(logs.viewModel.place.key)
    }

    @Test
    fun aCopyIsSaidOnce() = runTest {
        val logs = shown()
        logs.viewModel.onIntent(LogsIntent.Copied(lines = 3000, of = 5000))
        assertEquals(Copied(3000, 5000), logs.state.copied)
        logs.viewModel.onIntent(LogsIntent.CopiedSaid)
        assertNull(logs.state.copied)

        logs.viewModel.onIntent(LogsIntent.Copied(lines = 3000, of = 5000, refused = true))
        assertEquals(Copied(3000, 5000, refused = true), logs.state.copied)
    }

    /**
     * The notice of a refused copy goes at a lock, as the other does when the lock clears the
     * copy. The lock removes the screen and its ten seconds with it, so the notice came back with the log after the unlock.
     */
    @Test
    fun aRefusedCopysNoticeGoesAtALock() = runTest {
        val logs = shown()
        logs.viewModel.onIntent(LogsIntent.Copied(lines = 3000, of = 3000, refused = true))
        runCurrent()
        assertEquals(Copied(3000, 3000, refused = true), logs.state.copied, "said while unlocked")

        sessions.disposeAll()
        runCurrent()
        assertNull(logs.state.copied, "gone with the lock")
        sessions.resume()
        runCurrent()
        assertNull(logs.state.copied, "and not back after the unlock")

        logs.viewModel.onIntent(LogsIntent.Copied(lines = 2, of = 2, refused = true))
        logs.viewModel.onIntent(LogsIntent.Copied(lines = 1, of = 1))
        sessions.disposeAll()
        runCurrent()
        assertEquals(Copied(1, 1), logs.state.copied, "the lock ends a refusal only; the copier ends the notice of a copy")
    }

    /** Granted in place, every screen loads again by itself, and so does the log: from its start, as none was read. */
    @Test
    fun aLocalNetworkRefusalIsResolvedInPlace() = runTest {
        sessions.failures[DemoTalos.homelab.id] = TalosFailure.LocalNetworkDenied("10.20.0.11", LocalNetworkPermission.NOT_ASKED)
        val logs = shown()
        assertIs<TalosFailure.LocalNetworkDenied>(logs.state.failure)

        sessions.failures.remove(DemoTalos.homelab.id)
        logs.viewModel.onIntent(LogsIntent.Resolve)
        runCurrent()
        assertEquals(1, network.requests)
        assertEquals(LogsContent.LINES, logs.state.content)
        assertEquals(LogLimits.DEFAULT_TAIL_LINES, stream.tailLines)
    }
}
