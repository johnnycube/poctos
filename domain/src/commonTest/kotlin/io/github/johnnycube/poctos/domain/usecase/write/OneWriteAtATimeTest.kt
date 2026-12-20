package io.github.johnnycube.poctos.domain.usecase.write

import app.cash.turbine.test
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SameCluster
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.domain.write.MachineHolds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Spec, "One write at a time": nothing is sent to a machine while an earlier write to it has no end, whichever
 * screen, registration or run of the app sent that one; and that always ends.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OneWriteAtATimeTest {
    private val kit = WriteKit()
    private val send = kit.send()
    private val earlier = WriteResult.NotSent(NotSentReason.EARLIER_WRITE)
    private val worker = WriteKit.worker
    private val machine = SameCluster.of(kit.cluster, emptyList()).machine(worker)
    private val otherCa = CaFingerprint("ff".repeat(32))

    /** Another registration, with its window open: the same cluster imported again unless [ca] says otherwise. */
    private suspend fun register(id: String, ca: CaFingerprint = kit.cluster.caFingerprint): TalosCluster {
        val again = kit.cluster.copy(id = ClusterId(id), name = id, caFingerprint = ca)
        kit.clusters.save(again)
        openWindow(again.id)
        return again
    }

    private fun openWindow(id: ClusterId = kit.cluster.id) {
        checkNotNull(kit.window.open(id, kit.window.lockEpoch))
    }

    private suspend fun SendMachineWrite.reboot(
        target: WriteTarget = worker,
        through: ClusterId = kit.cluster.id,
        acknowledged: String? = null,
    ): WriteResult =
        this(through, target, MachineAction.Reboot, typed(through, target, MachineAction.Reboot, acknowledgedUnknown = acknowledged))

    private fun sentBy(id: ClusterId = kit.cluster.id) = kit.sessions.session(id).writes.sent.size

    /** The app after its process ended: what was in memory is gone, the log and the registrations are not. */
    private fun restarted(): SendMachineWrite =
        kit.authority.sendMachineWrite(
            kit.clusters,
            kit.sessions,
            kit.log,
            kit.seen,
            kit.time,
            kit.ids,
            MachineHolds(kit.log, kit.time, kit.time),
        )

    /** The machine at [from] answers at [at] too, and says its name is [hostname]. */
    private fun answersAt(at: String, hostname: String, from: String = worker.node, id: ClusterId = kit.cluster.id): WriteTarget {
        val machines = kit.sessions.session(id).machines
        val machine = machines.getValue(from)
        machines[at] = machine.copy(identity = machine.identity.copy(hostname = hostname))
        return WriteTarget(at, hostname, controlPlane = false)
    }

    @Test
    fun anAcceptedWriteHoldsItsMachineAndTheSecondIsLoggedAsNotSent() = runTest {
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot())
        assertEquals(earlier, send.reboot())
        assertEquals(earlier, send(kit.cluster.id, worker, MachineAction.Shutdown, typed(kit.cluster.id, worker, MachineAction.Shutdown)))
        assertEquals(1, sentBy())
        assertEquals(ActionOutcome.NOT_SENT to "EARLIER_WRITE", kit.log.all.last().let { it.outcome to it.detail })
        assertEquals(kit.cluster.caFingerprint, kit.log.all.first().ca)
    }

    @Test
    fun aSecondRegistrationOfTheClusterGetsNothingPastTheHold() = runTest {
        openWindow()
        val again = register("lab-again")
        assertIs<WriteResult.Accepted>(send.reboot())
        assertEquals(earlier, send.reboot(through = again.id))
        assertEquals(0, sentBy(again.id))
    }

    @Test
    fun aWriteWithoutAnAnswerHoldsTooThroughEveryRegistration() = runTest {
        openWindow()
        val again = register("lab-again")
        kit.session.writes.hold = CompletableDeferred()
        val first = async { send.reboot() }
        runCurrent()
        assertEquals(earlier, send.reboot())
        assertEquals(earlier, send.reboot(through = again.id))
        kit.session.writes.release()
        assertIs<WriteResult.Accepted>(first.await())
        assertEquals(1, sentBy() + sentBy(again.id))
    }

    /** Discovery gives the machine another address, or the address another name: the cautious side is the same machine. */
    @Test
    fun theAddressOrTheNameIsEnoughToBeTheSameMachine() = runTest {
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot())
        assertEquals(earlier, send.reboot(answersAt("10.20.0.99", worker.hostname)), "its name at another address")
        assertEquals(earlier, send.reboot(answersAt(worker.node, "renamed")), "another name at its address")
        assertEquals(1, sentBy())
    }

    @Test
    fun anotherMachineAndAnotherClusterAreNotHeld() = runTest {
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot())
        assertIs<WriteResult.Accepted>(send.reboot(WriteTarget("10.20.0.22", "talos-worker-2", controlPlane = false)))
        // The same address and the same name behind another CA is another machine, also as the log tells it.
        val other = register("other", otherCa)
        assertIs<WriteResult.Accepted>(send.reboot(through = other.id))
        assertIs<WriteResult.Accepted>(restarted().reboot(through = register("third", CaFingerprint("ee".repeat(32))).id))
    }

    @Test
    fun theHoldEndsTenMinutesAfterTheAnswer() = runTest {
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot())
        kit.time.advanceBy(MachineHolds.AT_MOST - 1.seconds)
        openWindow()
        assertEquals(earlier, send.reboot())
        kit.time.advanceBy(1.seconds)
        assertIs<WriteResult.Accepted>(send.reboot())
    }

    /** Even a write whose answer never comes, and that nothing ends, holds its machine no longer than that. */
    @Test
    fun aClaimThatNobodyEndsEndsByItself() = runTest {
        openWindow()
        send.reboot()
        val row = kit.log.all.first()
        val holds = MachineHolds(kit.log, kit.time, kit.time)
        kit.time.advanceBy(MachineHolds.AT_MOST)
        assertNull(holds.claim(machine, row.copy(attempt = "never-answered")))
        assertEquals(false, holds.of(machine)?.accepted)
        kit.time.advanceBy(MachineHolds.AT_MOST - 1.seconds)
        assertNotNull(holds.of(machine))
        kit.time.advanceBy(1.seconds)
        assertNull(holds.of(machine))
        assertNull(holds.claim(machine, row.copy(attempt = "the next")))
    }

    @Test
    fun aWriteThatLeftNothingUnderWayHoldsNothing() = runTest {
        openWindow()
        for (result in listOf(
            WriteResult.Refused(TalosFailure.Timeout),
            WriteResult.NotSent(NotSentReason.LAPSED),
            WriteResult.Unknown("TIMEOUT"),
        )) {
            kit.session.writes.answer = { result }
            assertEquals(result, send.reboot())
        }
        kit.session.writes.answer = { WriteResult.Accepted("actor") }
        assertIs<WriteResult.Accepted>(send.reboot(acknowledged = "attempt-3"))
    }

    // Two sends at once.

    /** Both confirmed, both past every check but the claim: exactly one goes out, also when the other one was first to ask. */
    @Test
    fun ofTwoSendsAtOnceOneGoesOut() = runTest {
        openWindow()
        val again = register("lab-again")
        // Every reading of the log lets the other send go on: a check apart from its claim would pass twice.
        kit.log.onRead = { yield() }
        val results = listOf(kit.cluster.id, again.id, kit.cluster.id).map { async { send.reboot(through = it) } }.awaitAll()
        assertEquals(1, results.count { it is WriteResult.Accepted }, "$results")
        assertEquals(2, results.count { it == earlier }, "$results")
        assertEquals(1, sentBy() + sentBy(again.id))
    }

    /** The second claim runs whole between the first one's check and its taking: the clock is read there, so it is certain. */
    @Test
    fun aClaimThatComesBetweenAnothersCheckAndItsTakingWins() = runTest {
        openWindow()
        send.reboot()
        val row = kit.log.all.first()
        var between: (() -> Unit)? = null
        val clock = object : TimeSource.WithComparableMarks {
            override fun markNow(): ComparableTimeMark {
                between?.let { act ->
                    between = null
                    act()
                }
                return kit.time.markNow()
            }
        }
        val holds = MachineHolds(kit.log, kit.time, clock)
        between = { assertNull(holds.claim(machine, row.copy(attempt = "inner"))) }
        assertEquals("inner", holds.claim(machine, row.copy(attempt = "outer"))?.attempt)
        assertNull(between)
    }

    /** The result of [second], which is past its first checks before [meanwhile] begins and goes on when that is over. */
    private suspend fun TestScope.pastItsFirstChecks(
        second: suspend (SendMachineWrite) -> WriteResult,
        meanwhile: suspend () -> Unit,
    ): WriteResult {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val slow = object : ClusterSessions by kit.sessions {
            override suspend fun open(id: ClusterId) = kit.sessions.open(id).also {
                entered.complete(Unit)
                gate.await()
            }
        }
        val result = async { second(kit.send(sessions = slow)) }
        entered.await()
        meanwhile()
        gate.complete(Unit)
        return result.await()
    }

    /** The second send asked before the first one was there, so only the claim can refuse it. */
    @Test
    fun aWriteThatWentOutMeanwhileIsFoundByTheClaim() = runTest {
        openWindow()
        val again = register("lab-again")
        val second = pastItsFirstChecks({ it.reboot(through = again.id) }) { assertIs<WriteResult.Accepted>(send.reboot()) }
        assertEquals(earlier, second)
        assertEquals(1, sentBy() + sentBy(again.id))
        assertEquals(ActionOutcome.NOT_SENT to "EARLIER_WRITE", kit.log.all.last().let { it.outcome to it.detail })
    }

    /** The other send ended unknown while this one was being checked: its confirmation does not name that one. */
    @Test
    fun anUnknownOutcomeThatCameMeanwhileMustBeNamedToo() = runTest {
        openWindow()
        val again = register("lab-again")
        kit.session.writes.answer = { WriteResult.Unknown("TIMEOUT") }
        val second = pastItsFirstChecks({ it.reboot(through = again.id) }) {
            assertEquals(WriteResult.Unknown("TIMEOUT"), send.reboot())
        }
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), second)
        assertEquals(0, sentBy(again.id))
        assertEquals(ActionOutcome.NOT_SENT to "NOT_CONFIRMED", kit.log.all.last().let { it.outcome to it.detail })
    }

    /** Decision 5: the unknown outcome of the same machine, whichever registration sent it and at whichever address. */
    @Test
    fun anUnknownOutcomeThroughAnotherRegistrationMustBeNamed() = runTest {
        openWindow()
        val again = register("lab-again")
        kit.session.writes.answer = { WriteResult.Unknown("TIMEOUT") }
        assertIs<WriteResult.Unknown>(send.reboot())
        val notNamed = WriteResult.NotSent(NotSentReason.NOT_CONFIRMED)
        assertEquals(notNamed, send.reboot(through = again.id))
        assertEquals(notNamed, send.reboot(answersAt("10.20.0.99", worker.hostname, id = again.id), through = again.id))
        val plan = PlanMachineWrite(kit.clusters, kit.sessions, kit.window, kit.log, kit.seen, kit.time)
        val ready = assertIs<WritePlan.Ready>(plan(again.id, worker, MachineActionKind.REBOOT))
        assertEquals("attempt-1", ready.previousUnknown?.attempt, "the sheet names the one the send asks for")
        assertIs<WriteResult.Accepted>(send.reboot(through = again.id, acknowledged = "attempt-1"))
    }

    // After a restart of the app.

    @Test
    fun anAcceptedWriteStillHoldsAfterARestart() = runTest {
        openWindow()
        val again = register("lab-again")
        assertIs<WriteResult.Accepted>(send.reboot())
        kit.time.advanceBy(4.minutes)
        openWindow()
        openWindow(again.id)
        val app = restarted()
        assertEquals(earlier, app.reboot())
        assertEquals(earlier, app.reboot(through = again.id))
        assertEquals(earlier, app.reboot(answersAt("10.20.0.99", worker.hostname)))
        kit.time.advanceBy(6.minutes - 1.seconds)
        assertEquals(earlier, app.reboot())
        kit.time.advanceBy(1.seconds)
        openWindow()
        assertIs<WriteResult.Accepted>(app.reboot())
        assertEquals(2, sentBy())
    }

    @Test
    fun aStartedRowAloneIsUnknownAfterARestartAndHoldsNothing() = runTest {
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot())
        val log = kit.log.all.first()
        val fresh = WriteKit()
        fresh.log.append(log)
        fresh.openWindow()
        val app = fresh.send()
        val unnamed = typed(kit.cluster.id, worker, MachineAction.Reboot)
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), app(fresh.cluster.id, worker, MachineAction.Reboot, unnamed))
        val named = typed(kit.cluster.id, worker, MachineAction.Reboot, acknowledgedUnknown = log.attempt)
        assertIs<WriteResult.Accepted>(app(fresh.cluster.id, worker, MachineAction.Reboot, named))
    }

    /** Removed and imported again, the cluster has another id; its CA in the log says that it is the same one. */
    @Test
    fun aRegistrationRemovedSinceStillHolds() = runTest {
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot())
        kit.clusters.remove(kit.cluster.id)
        val again = register("imported-again")
        assertEquals(earlier, send.reboot(through = again.id), "in the same run")
        assertEquals(earlier, restarted().reboot(through = again.id), "after a restart")
    }

    /** A row from before the log kept the CA is judged by the registration that sent it. */
    @Test
    fun aRowWithoutACaHoldsThroughTheRegistrationsOfItsCluster() = runTest {
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot())
        val old = WriteKit()
        kit.log.all.forEach { old.log.append(it.copy(ca = null)) }
        old.openWindow()
        assertEquals(earlier, old.send()(old.cluster.id, worker, MachineAction.Reboot, typed(old.cluster.id, worker, MachineAction.Reboot)))
    }

    // The wall clock.

    @Test
    fun aWallClockThatJumpsFreesNoWriteOfThisRun() = runTest {
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot())
        for (jump in listOf(1.days, -30.days)) {
            kit.time.jumpWallClock(kit.time.now() + jump)
            assertEquals(earlier, send.reboot(), "$jump")
        }
        kit.time.advanceBy(MachineHolds.AT_MOST)
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot(), "nor does it hold for good")
    }

    @Test
    fun aWallClockThatJumpedBackHoldsAnEarlierRunsWriteForTenMinutesAndNotForGood() = runTest {
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot())
        kit.time.jumpWallClock(kit.time.now() - 30.days)
        val app = restarted()
        assertEquals(earlier, app.reboot())
        kit.time.advanceBy(MachineHolds.AT_MOST - 1.seconds)
        openWindow()
        assertEquals(earlier, app.reboot())
        kit.time.advanceBy(1.seconds)
        assertIs<WriteResult.Accepted>(app.reboot())
    }

    /** Once this run knows the write, its time is the monotonic clock's too. */
    @Test
    fun aWallClockThatJumpsAfterTheRestartFreesNothingThatWasSeen() = runTest {
        openWindow()
        assertIs<WriteResult.Accepted>(send.reboot())
        val app = restarted()
        assertEquals(earlier, app.reboot())
        kit.time.jumpWallClock(kit.time.now() + 1.days)
        assertEquals(earlier, app.reboot())
    }

    // What the log and a cancellation may do.

    @Test
    fun aLogThatCannotBeReadSendsNothing() = runTest {
        openWindow()
        kit.log.unreadable = true
        assertEquals(WriteResult.NotSent(NotSentReason.LOG_UNAVAILABLE), send.reboot())
        kit.log.unreadable = false
        // Readable at first, and gone by the last look, after the claim.
        val gone = object : ClusterSessions by kit.sessions {
            override suspend fun open(id: ClusterId) = kit.sessions.open(id).also { kit.log.unreadable = true }
        }
        assertEquals(WriteResult.NotSent(NotSentReason.LOG_UNAVAILABLE), kit.send(sessions = gone).reboot())
        kit.log.unreadable = false
        assertEquals(0, sentBy())
        assertIs<WriteResult.Accepted>(send.reboot(), "and nothing is held by it")
    }

    @Test
    fun withoutItsStartedRowAWriteHoldsNothing() = runTest {
        openWindow()
        kit.log.failing = true
        assertEquals(WriteResult.NotSent(NotSentReason.LOG_UNAVAILABLE), send.reboot())
        kit.log.failing = false
        assertIs<WriteResult.Accepted>(send.reboot())
    }

    /** Decision 8: a cancellation that comes out of the log after the send is no "not sent", and frees nothing. */
    @Test
    fun aCancellationAfterTheSendIsNotToldAsNotSent() = runTest {
        openWindow()
        kit.log.onAppend = { if (it.outcome == ActionOutcome.ACCEPTED) throw CancellationException("the database closed") }
        assertEquals(WriteResult.Accepted("actor-1"), send.reboot())
        kit.log.onAppend = {}
        assertEquals(earlier, send.reboot())
        kit.session.writes.sent.clear()
        kit.time.advanceBy(MachineHolds.AT_MOST)
        openWindow()
        kit.log.onAppend = { if (it.outcome == ActionOutcome.UNKNOWN) throw CancellationException("the database closed") }
        kit.session.writes.answer = { WriteResult.Unknown("TIMEOUT") }
        assertEquals(WriteResult.Unknown("TIMEOUT"), send.reboot(acknowledged = "attempt-1"))
    }

    @Test
    fun aCancellationFromElsewhereBeforeTheSendIsNotSent() = runTest {
        openWindow()
        val stopped = kit.authority.sendMachineWrite(
            kit.clusters,
            kit.sessions,
            kit.log,
            kit.seen,
            kit.time,
            { throw CancellationException("closed") },
            kit.holds,
        )
        assertEquals(WriteResult.NotSent(NotSentReason.CANCELLED), stopped.reboot())
        kit.log.onAppend = { if (it.outcome == ActionOutcome.STARTED) throw CancellationException("the database closed") }
        assertEquals(WriteResult.NotSent(NotSentReason.LOG_UNAVAILABLE), send.reboot())
        assertEquals(0, sentBy())
    }

    /** A screen that goes away after the claim leaves the hold of a write that went out. */
    @Test
    fun aCancelDuringTheSendKeepsTheHold() = runTest {
        openWindow()
        kit.session.writes.hold = CompletableDeferred()
        val first = launch { send.reboot() }
        runCurrent()
        first.cancel()
        assertEquals(earlier, send.reboot())
        kit.session.writes.release()
        runCurrent()
        assertEquals(earlier, send.reboot())
    }

    // What a screen sees, and the end by the machine.

    @Test
    fun theHoldIsShownThroughEveryRegistrationUntilItsEnd() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.openWindow()
        kit.clusters.save(kit.cluster.copy(id = ClusterId("lab-again")))
        ObserveWriteHold(kit.clusters, kit.holds)(ClusterId("lab-again"), worker).test {
            assertNull(awaitItem())
            kit.session.writes.hold = CompletableDeferred()
            val sending = backgroundScope.launch {
                kit.send()(kit.cluster.id, worker, MachineAction.Shutdown, typed(kit.cluster.id, worker, MachineAction.Shutdown))
            }
            assertEquals(false, awaitItem()?.accepted)
            kit.session.writes.release()
            sending.join()
            val held = assertNotNull(awaitItem())
            assertEquals(
                listOf(MachineActionKind.SHUTDOWN, true, Duration.ZERO, 10.minutes),
                listOf(held.action, held.accepted, held.sentAgo, held.left),
            )
            for (minute in 1..9) {
                val next = assertNotNull(awaitItem())
                assertEquals(minute.minutes to (10 - minute).minutes, next.sentAgo to next.left)
            }
            assertNull(awaitItem())
            assertEquals(MachineHolds.AT_MOST.inWholeMilliseconds, testScheduler.currentTime)
        }
    }

    private val running = Outcome.Success(Fixtures.runningStatus())
    private val rebooting = status(MachineStage.REBOOTING)
    private val gone = Outcome.Failure(TalosFailure.Unreachable("no route to host"))

    private fun status(stage: MachineStage) = Outcome.Success(MachineStatus(stage, ready = false, unmetConditions = emptyList()))

    /** Decision 7: the first ready frees nothing; the machine that stayed ready for 15 seconds does, on every screen. */
    @Test
    fun theHoldEndsOnceTheMachineStaysBack() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.openWindow()
        val send = kit.send()
        suspend fun reboot() = send(kit.cluster.id, worker, MachineAction.Reboot, typed(kit.cluster.id, worker, MachineAction.Reboot))
        assertIs<WriteResult.Accepted>(reboot())
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(rebooting, running))
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time, kit.holds)
        val followed = backgroundScope.launch {
            follow(kit.cluster.id, worker.node, follow.start(kit.cluster.id, worker.node, MachineActionKind.REBOOT)).toList()
        }
        advanceTimeBy(FollowMachineWrite.POLL + FollowMachineWrite.READY_FOR - 1.seconds)
        assertEquals(earlier, reboot(), "ready, but not for long enough")
        advanceTimeBy(2.seconds)
        assertTrue(followed.isCompleted)
        assertIs<WriteResult.Accepted>(reboot())
    }

    private suspend fun TestScope.shutDown(kit: WriteKit, vararg looks: Outcome<MachineStatus>): FollowState {
        kit.openWindow()
        val shutdown = typed(kit.cluster.id, worker, MachineAction.Shutdown)
        assertIs<WriteResult.Accepted>(kit.send()(kit.cluster.id, worker, MachineAction.Shutdown, shutdown))
        kit.session.statusScript[worker.node] = ArrayDeque(looks.toList())
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time, kit.holds)
        return follow(kit.cluster.id, worker.node, follow.start(kit.cluster.id, worker.node, MachineActionKind.SHUTDOWN))
            .first { it.step == FollowStep.OFF || it.step == FollowStep.BACK }
    }

    /** A phone without its network sees what a machine that is off looks like. So "off" frees nothing; the 10 minutes do. */
    @Test
    fun aMachineThatReadsOffIsStillHeld() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        suspend fun reboot() = kit.send()(kit.cluster.id, worker, MachineAction.Reboot, typed(kit.cluster.id, worker, MachineAction.Reboot))
        val off = shutDown(kit, status(MachineStage.SHUTTING_DOWN), gone)
        assertEquals(FollowStep.OFF, off.step)
        kit.openWindow()
        assertEquals(earlier, reboot())
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time, kit.holds)
        assertTrue(follow(kit.cluster.id, worker.node, off).toList().last().done)
        assertEquals(MachineHolds.AT_MOST.inWholeMilliseconds, testScheduler.currentTime, "nothing is looked at for good")
        kit.openWindow()
        assertIs<WriteResult.Accepted>(reboot())
    }

    /** Switched on by hand while poctos still looks: free once it was ready for 15 seconds. */
    @Test
    fun aMachineSwitchedOnAgainIsFreeOnceItIsBack() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        val looks = listOf(status(MachineStage.SHUTTING_DOWN)) + List(5) { gone } + running
        assertEquals(FollowStep.BACK, shutDown(kit, *looks.toTypedArray()).step)
        assertTrue(testScheduler.currentTime < 1.minutes.inWholeMilliseconds)
        assertNull(kit.holds.of(machine))
    }

    /**
     * The phone slept between the start and the answer. The 10 minutes are the answer's, in the run that sent the write and,
     * by the time of its accepted row, in the next one.
     */
    @Test
    fun theTenMinutesCountFromALateAnswerAlsoAfterARestart() = runTest {
        openWindow()
        kit.session.writes.hold = CompletableDeferred()
        val first = async { send.reboot() }
        runCurrent()
        kit.time.advanceBy(5.minutes)
        kit.session.writes.release()
        assertIs<WriteResult.Accepted>(first.await())
        kit.time.advanceBy(MachineHolds.AT_MOST - 1.seconds)
        val restarted = MachineHolds(kit.log, kit.time, kit.time)
        for (holds in listOf(kit.holds, restarted)) assertEquals("attempt-1", holds.of(machine)?.attempt)
        kit.time.advanceBy(1.seconds)
        for (holds in listOf(kit.holds, restarted, MachineHolds(kit.log, kit.time, kit.time))) assertNull(holds.of(machine))
    }

    // Two control plane nodes of one cluster: each judgement counts on the other node.

    private val cp1 = WriteKit.controlPlane
    private val cp2 = WriteTarget("10.20.0.12", "talos-cp-2", controlPlane = true)
    private val noQuorum = WriteResult.NotSent(NotSentReason.ETCD_QUORUM)

    /** Both are judged before either has its started row, unless the second waits for it. */
    @Test
    fun ofTwoControlPlaneNodesAtOnceOneIsSent() = runTest {
        openWindow()
        val again = register("lab-again")
        val both = CompletableDeferred<Unit>()
        var started = 0
        kit.log.onAppend = {
            if (it.outcome == ActionOutcome.STARTED) {
                if (++started == 1) withTimeoutOrNull(5.seconds) { both.await() } else both.complete(Unit)
            }
        }
        val results = listOf(async { send.reboot(cp1) }, async { send.reboot(cp2, through = again.id) }).awaitAll()
        assertEquals(1, results.count { it is WriteResult.Accepted }, "$results")
        assertEquals(1, results.count { it == noQuorum }, "$results")
        assertEquals(1, sentBy() + sentBy(again.id))
    }

    /** The turn ends with the started row: the next one is judged, and refused, while the node has not answered yet. */
    @Test
    fun theNextControlPlaneNodeDoesNotWaitForTheAnswer() = runTest {
        openWindow()
        kit.session.writes.hold = CompletableDeferred()
        val first = async { send.reboot(cp1) }
        runCurrent()
        val before = testScheduler.currentTime
        assertEquals(noQuorum, send.reboot(cp2))
        assertEquals(before, testScheduler.currentTime)
        kit.session.writes.release()
        assertIs<WriteResult.Accepted>(first.await())
    }

    /** A log that hangs, and a screen that goes away, at the judgement: the turn ends, and the next one is judged. */
    @Test
    fun aTurnEndsWhenTheLogHangsOrItsWriteIsCancelled() = runTest {
        openWindow()
        // The judgement reads the log once for each other node; the hold is asked before it.
        fun hangInTheJudgement() {
            var reads = 0
            kit.log.onRead = { if (++reads > 1) awaitCancellation() }
        }
        hangInTheJudgement()
        val before = testScheduler.currentTime
        assertEquals(noQuorum, send.reboot(cp1))
        assertEquals(SendMachineWrite.JUDGE_BOUND.inWholeMilliseconds, testScheduler.currentTime - before)

        hangInTheJudgement()
        val cancelled = launch { send.reboot(cp1) }
        runCurrent()
        kit.log.onRead = {}
        val waiting = async { send.reboot(cp2) }
        runCurrent()
        assertTrue(waiting.isActive, "its turn comes after the first one's")
        cancelled.cancel()
        assertIs<WriteResult.Accepted>(waiting.await())
        assertEquals(1, sentBy())
    }

    /** A turn is one cluster's: another cluster's control plane does not wait for it. */
    @Test
    fun aTurnHoldsUpNoOtherCluster() = runTest {
        openWindow()
        val other = register("other", otherCa)
        val turn = kit.holds.etcdTurn(kit.cluster.caFingerprint)
        turn.take()
        val before = testScheduler.currentTime
        assertIs<WriteResult.Accepted>(send.reboot(cp1, through = other.id))
        assertEquals(before, testScheduler.currentTime)
        turn.end()
    }

    /** Waiting for a turn can be cancelled, and takes none. */
    @Test
    fun aCancelledWaitForATurnLeavesItFree() = runTest {
        openWindow()
        val first = kit.holds.etcdTurn(kit.cluster.caFingerprint)
        first.take()
        val waiting = launch { send.reboot(cp1) }
        runCurrent()
        waiting.cancelAndJoin()
        assertEquals("CANCELLED", kit.log.all.single().detail)
        first.end()
        assertIs<WriteResult.Accepted>(send.reboot(cp1))
    }

    /** The late follow of the first write sees the machine back; that ends nothing of the second one. */
    @Test
    fun theFollowOfAnEarlierWriteEndsNoOtherHold() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.openWindow()
        val send = kit.send()
        suspend fun reboot() = send(kit.cluster.id, worker, MachineAction.Reboot, typed(kit.cluster.id, worker, MachineAction.Reboot))
        assertIs<WriteResult.Accepted>(reboot())
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time, kit.holds)
        val first = follow.start(kit.cluster.id, worker.node, MachineActionKind.REBOOT)
        advanceTimeBy(MachineHolds.AT_MOST)
        kit.openWindow()
        assertIs<WriteResult.Accepted>(reboot())
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(rebooting, running))
        assertEquals(FollowStep.BACK, follow(kit.cluster.id, worker.node, first).toList().last().step)
        assertEquals(earlier, reboot())
    }

    /** One failed look and a machine that never restarted free nothing. */
    @Test
    fun aFailedLookAndAMachineThatRunsDoNotEndTheHold() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.openWindow()
        val send = kit.send()
        suspend fun reboot() = send(kit.cluster.id, worker, MachineAction.Reboot, typed(kit.cluster.id, worker, MachineAction.Reboot))
        assertIs<WriteResult.Accepted>(reboot())
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(gone, running))
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time, kit.holds)
        follow(kit.cluster.id, worker.node, follow.start(kit.cluster.id, worker.node, MachineActionKind.REBOOT)).take(20).toList()
        assertEquals(earlier, reboot())
        assertEquals(false, kit.holds.of(machine)?.seenLeaving)
    }

    /** After a restart the follow goes on from the write's own time and ends its hold; a screen that takes over knows of the departure. */
    @Test
    fun aFollowTakenOverEndsTheHoldToo() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.openWindow()
        val reboot = typed(kit.cluster.id, worker, MachineAction.Reboot)
        assertIs<WriteResult.Accepted>(kit.send()(kit.cluster.id, worker, MachineAction.Reboot, reboot))
        val holds = MachineHolds(kit.log, kit.time, testScheduler.timeSource)
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time, holds)
        val hold = assertNotNull(holds.of(machine))
        assertFalse(follow.start(hold, worker).seenLeaving)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(rebooting))
        val left = backgroundScope.launch { follow(kit.cluster.id, worker.node, follow.start(hold, worker)).toList() }
        runCurrent()
        left.cancel()
        val taken = follow.start(assertNotNull(holds.of(machine)), worker)
        assertTrue(taken.seenLeaving)
        assertEquals(hold.since, taken.startedAt)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(running))
        assertEquals(FollowStep.BACK, follow(kit.cluster.id, worker.node, taken).toList().last().step)
        assertNull(holds.of(machine))
    }

    // Only the machine the write was confirmed for ends its hold.

    private class Held(val kit: WriteKit, val follow: FollowMachineWrite)

    /** The worker took a reboot, and its follower saw it leave. */
    private suspend fun TestScope.heldAndSeenLeaving(): Held {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.openWindow()
        assertIs<WriteResult.Accepted>(kit.send().reboot())
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(rebooting))
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time, kit.holds)
        follow(kit.cluster.id, worker.node, follow.start(kit.cluster.id, worker.node, MachineActionKind.REBOOT)).first()
        assertEquals(true, kit.holds.of(machine)?.seenLeaving)
        return Held(kit, follow)
    }

    private fun WriteKit.nodeSays(node: String, hostname: String, from: String = node) {
        val machine = session.machines.getValue(from)
        session.machines[node] = machine.copy(identity = machine.identity.copy(hostname = hostname))
    }

    private suspend fun TestScope.look(held: Held, shown: WriteTarget, from: FollowState, looks: Int): FollowState =
        held.follow(held.kit.cluster.id, shown.node, from).take(looks).toList().last()

    private suspend fun Held.adoptedBy(shown: WriteTarget): FollowState = follow.start(assertNotNull(kit.holds.of(machine)), shown)

    /** Two nodes with one name hold each other, but the one that runs all along is not the other one back. */
    @Test
    fun aRunningMachineOfTheSameNameEndsNoHold() = runTest {
        val held = heldAndSeenLeaving()
        val twin = WriteTarget("10.20.0.77", worker.hostname, controlPlane = false)
        held.kit.nodeSays(twin.node, worker.hostname, from = worker.node)
        held.kit.session.statusScript[twin.node] = ArrayDeque(listOf(running))
        val last = look(held, twin, held.adoptedBy(twin), looks = 10)
        assertEquals(FollowStep.WAITING, last.step)
        assertFalse(last.seenLeaving)
        assertNotNull(held.kit.holds.of(machine))
    }

    /** What a screen sees another address do says nothing to the follower that looks at the machine itself. */
    @Test
    fun aDepartureAtAnotherAddressIsNotHandedOn() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.openWindow()
        assertIs<WriteResult.Accepted>(kit.send().reboot())
        val held = Held(kit, FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time, kit.holds))
        val twin = WriteTarget("10.20.0.77", worker.hostname, controlPlane = false)
        kit.nodeSays(twin.node, worker.hostname, from = worker.node)
        kit.session.statusScript[twin.node] = ArrayDeque(listOf(rebooting))
        assertTrue(look(held, twin, held.adoptedBy(twin), looks = 1).seenLeaving)
        assertEquals(false, kit.holds.of(machine)?.seenLeaving)
    }

    /** The address of the machine that left belongs to another one now, which is running and ready: not the machine back. */
    @Test
    fun anotherMachineAtTheAddressEndsNoHold() = runTest {
        val held = heldAndSeenLeaving()
        held.kit.nodeSays(worker.node, "talos-worker-9")
        held.kit.session.statusScript[worker.node] = ArrayDeque(listOf(running))
        val sender = look(held, worker, held.adoptedBy(worker), looks = 10)
        assertEquals(FollowStep.SETTLING, sender.step)
        assertNotNull(held.kit.holds.of(machine))
        // The screen of the other machine has the address, not the name.
        val other = held.adoptedBy(worker.copy(hostname = "talos-worker-9"))
        assertFalse(other.seenLeaving)
        assertEquals(FollowStep.WAITING, look(held, worker, other, looks = 10).step)
        // The machine itself got its address back.
        held.kit.nodeSays(worker.node, worker.hostname)
        assertEquals(FollowStep.BACK, look(held, worker, held.adoptedBy(worker), looks = 10).step)
        assertNull(held.kit.holds.of(machine))
    }

    /** A machine that cannot say who it is keeps its hold, until it can or the 10 minutes are over. */
    @Test
    fun aMachineThatCannotSayItsNameKeepsTheHold() = runTest {
        val held = heldAndSeenLeaving()
        held.kit.session.statusScript[worker.node] = ArrayDeque(listOf(running))
        held.kit.session.failures[TalosCall.IDENTITY] = TalosFailure.Timeout
        val last = look(held, worker, held.adoptedBy(worker), looks = 10)
        assertEquals(FollowStep.SETTLING, last.step)
        assertNotNull(held.kit.holds.of(machine))
        held.kit.session.failures.clear()
        assertEquals(FollowStep.BACK, look(held, worker, last, looks = 10).step)
        assertNull(held.kit.holds.of(machine))
    }

    /** The same machine came up at another address: the screen that sees it leave and stay ready there frees it. */
    @Test
    fun theMachineAtItsNewAddressEndsTheHold() = runTest {
        val held = heldAndSeenLeaving()
        val moved = worker.copy(node = "10.20.0.77")
        held.kit.nodeSays(moved.node, worker.hostname, from = worker.node)
        held.kit.session.statusScript[moved.node] = ArrayDeque(listOf(status(MachineStage.BOOTING), running))
        assertEquals(FollowStep.BACK, look(held, moved, held.adoptedBy(moved), looks = 10).step)
        assertNull(held.kit.holds.of(machine))
    }
}
