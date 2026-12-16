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
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.MachineHolds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * P2-34 (spec, "One write at a time"): nothing is sent to a machine while an earlier write to it has no end, whichever
 * screen, registration or run of the app sent that one; and that always ends.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OneWriteAtATimeTest {
    private val kit = WriteKit()
    private val send = kit.send()
    private val earlier = WriteResult.NotSent(NotSentReason.EARLIER_WRITE)
    private val worker = WriteKit.worker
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
    ): WriteResult = this(through, target, MachineAction.Reboot, Confirmation.Typed(target.hostname, acknowledgedUnknown = acknowledged))

    private fun sentBy(id: ClusterId = kit.cluster.id) = kit.sessions.session(id).writes.sent.size

    /** The app after its process ended: what was in memory is gone, the log and the registrations are not. */
    private fun restarted(): SendMachineWrite =
        kit.authority.sendMachineWrite(kit.clusters, kit.sessions, kit.log, kit.seen, kit.time, kit.ids, MachineHolds(kit.log, kit.time, kit.time))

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
        assertEquals(earlier, send(kit.cluster.id, worker, MachineAction.Shutdown, Confirmation.Typed(worker.hostname)))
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
        val machine = SameCluster.of(kit.cluster, emptyList()).machine(worker)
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
        for (result in listOf(WriteResult.Refused(TalosFailure.Timeout), WriteResult.NotSent(NotSentReason.LAPSED), WriteResult.Unknown("TIMEOUT"))) {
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

    /** The same on many threads: the check and the claim are one step, not two that a thread can come between. */
    @Test
    fun claimsFromManyThreadsNeverBothSucceed() = runTest {
        openWindow()
        send.reboot()
        val row = kit.log.all.first()
        val machine = SameCluster.of(kit.cluster, emptyList()).machine(worker)
        kit.time.advanceBy(MachineHolds.AT_MOST)
        withContext(Dispatchers.Default) {
            repeat(300) { round ->
                val holds = MachineHolds(kit.log, kit.time, kit.time)
                val start = CompletableDeferred<Unit>()
                val claims = List(8) { n ->
                    async {
                        start.await()
                        holds.claim(machine, row.copy(attempt = "$round-$n"))
                    }
                }
                start.complete(Unit)
                assertEquals(1, claims.awaitAll().count { it == null }, "round $round")
            }
        }
    }

    /** The other send ended unknown while this one was being checked: its confirmation does not name that one. */
    @Test
    fun anUnknownOutcomeThatCameMeanwhileMustBeNamedToo() = runTest {
        openWindow()
        val again = register("lab-again")
        kit.session.writes.hold = CompletableDeferred()
        kit.session.writes.answer = { WriteResult.Unknown("TIMEOUT") }
        // The second send is past its first checks when the first one is sent, and claims after that one ended.
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val slow = object : io.github.johnnycube.poctos.domain.port.ClusterSessions by kit.sessions {
            override suspend fun open(id: ClusterId) = kit.sessions.open(id).also {
                entered.complete(Unit)
                gate.await()
            }
        }
        val second = async { kit.send(sessions = slow).reboot(through = again.id) }
        entered.await()
        val first = async { send.reboot() }
        runCurrent()
        kit.session.writes.release()
        assertEquals(WriteResult.Unknown("TIMEOUT"), first.await())
        gate.complete(Unit)
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), second.await())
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
        val unnamed = Confirmation.Typed(worker.hostname)
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), app(fresh.cluster.id, worker, MachineAction.Reboot, unnamed))
        val named = Confirmation.Typed(worker.hostname, acknowledgedUnknown = log.attempt)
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
        assertEquals(earlier, old.send()(old.cluster.id, worker, MachineAction.Reboot, Confirmation.Typed(worker.hostname)))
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
        // Readable at first, and gone by the claim.
        var reads = 0
        kit.log.onRead = { check(++reads < 2) { "gone" } }
        assertEquals(WriteResult.NotSent(NotSentReason.LOG_UNAVAILABLE), send.reboot())
        kit.log.onRead = {}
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
            kit.clusters, kit.sessions, kit.log, kit.seen, kit.time, { throw CancellationException("closed") }, kit.holds,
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
            val sending = backgroundScope.launch { kit.send()(kit.cluster.id, worker, MachineAction.Shutdown, Confirmation.Typed(worker.hostname)) }
            assertEquals(false, awaitItem()?.accepted)
            kit.session.writes.release()
            sending.join()
            val held = assertNotNull(awaitItem())
            assertEquals(listOf(MachineActionKind.SHUTDOWN, true, Duration.ZERO, 10.minutes), listOf(held.action, held.accepted, held.sentAgo, held.left))
            for (minute in 1..9) {
                val next = assertNotNull(awaitItem())
                assertEquals(minute.minutes to (10 - minute).minutes, next.sentAgo to next.left)
            }
            assertNull(awaitItem())
            assertEquals(MachineHolds.AT_MOST.inWholeMilliseconds, testScheduler.currentTime)
        }
    }

    private val running = Outcome.Success(Fixtures.runningStatus())
    private val rebooting = Outcome.Success(MachineStatus(MachineStage.REBOOTING, ready = false, unmetConditions = emptyList()))

    /** Decision 7: the first ready frees nothing; the machine that stayed ready for 15 seconds does, on every screen. */
    @Test
    fun theHoldEndsOnceTheMachineStaysBack() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.openWindow()
        val send = kit.send()
        suspend fun reboot() = send(kit.cluster.id, worker, MachineAction.Reboot, Confirmation.Typed(worker.hostname))
        assertIs<WriteResult.Accepted>(reboot())
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(rebooting, running))
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time, kit.holds)
        val followed = backgroundScope.launch { follow(kit.cluster.id, worker.node, follow.start(kit.cluster.id, worker.node, MachineActionKind.REBOOT)).toList() }
        advanceTimeBy(FollowMachineWrite.POLL + FollowMachineWrite.READY_FOR - 1.seconds)
        assertEquals(earlier, reboot(), "ready, but not for long enough")
        advanceTimeBy(2.seconds)
        assertTrue(followed.isCompleted)
        assertIs<WriteResult.Accepted>(reboot())
    }

    /** The late follow of the first write sees the machine back; that ends nothing of the second one. */
    @Test
    fun theFollowOfAnEarlierWriteEndsNoOtherHold() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.openWindow()
        val send = kit.send()
        suspend fun reboot() = send(kit.cluster.id, worker, MachineAction.Reboot, Confirmation.Typed(worker.hostname))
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

    /** After a restart the follow goes on from the write's own time and ends its hold; a screen that takes over knows of the departure. */
    @Test
    fun aFollowTakenOverEndsTheHoldToo() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.openWindow()
        assertIs<WriteResult.Accepted>(kit.send()(kit.cluster.id, worker, MachineAction.Reboot, Confirmation.Typed(worker.hostname)))
        val machine = SameCluster.of(kit.cluster, emptyList()).machine(worker)
        val holds = MachineHolds(kit.log, kit.time, testScheduler.timeSource)
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time, holds)
        val hold = assertNotNull(holds.of(machine))
        assertFalse(follow.start(hold).seenLeaving)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(rebooting))
        val left = backgroundScope.launch { follow(kit.cluster.id, worker.node, follow.start(hold)).toList() }
        runCurrent()
        left.cancel()
        val taken = follow.start(assertNotNull(holds.of(machine)))
        assertTrue(taken.seenLeaving)
        assertEquals(hold.since, taken.startedAt)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(running))
        assertEquals(FollowStep.BACK, follow(kit.cluster.id, worker.node, taken).toList().last().step)
        assertNull(holds.of(machine))
    }
}
