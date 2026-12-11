package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class FollowMachineWriteTest {
    private val node = WriteKit.worker.node

    private fun status(stage: MachineStage, ready: Boolean = false) = Outcome.Success(MachineStatus(stage, ready, emptyList()))

    private val running = Outcome.Success(Fixtures.runningStatus())
    private val gone = Outcome.Failure(TalosFailure.Unreachable("connection refused"))

    @Test
    fun aRebootIsFollowedUntilTheMachineIsBack() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.session.statusScript[node] = ArrayDeque(
            listOf(running, status(MachineStage.REBOOTING), gone, gone, status(MachineStage.BOOTING), status(MachineStage.RUNNING), running),
        )
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time)
        val states = follow(kit.cluster.id, node, follow.start(MachineActionKind.REBOOT)).toList()
        assertEquals(
            listOf(FollowStep.WAITING, FollowStep.LEAVING, FollowStep.OUT_OF_REACH, FollowStep.OUT_OF_REACH, FollowStep.BOOTING, FollowStep.BOOTING, FollowStep.BACK),
            states.map { it.step },
        )
        assertTrue(states.last().done)
        assertEquals((FollowMachineWrite.POLL * 6).inWholeMilliseconds, testScheduler.currentTime)
    }

    /**
     * Review M1: endpoints [10.0.0.2, talos.lan] with talos.lan missing from the certificate. While 10.0.0.2 reboots,
     * talos-kmp reports talos.lan's missing name, not the endpoint out of reach; the follow still sees it leave and
     * come back.
     */
    @Test
    fun aRebootBehindAnEndpointWithoutItsNameIsFollowedUntilBack() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        val mismatch = Outcome.Failure(TalosFailure.ServerNameMismatch("talos.lan", listOf("10.0.0.2"), everyEndpoint = false))
        kit.session.statusScript[node] = ArrayDeque(listOf(running, mismatch, mismatch, status(MachineStage.BOOTING), running))
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time)
        val states = follow(kit.cluster.id, node, follow.start(MachineActionKind.REBOOT)).toList()
        assertEquals(
            listOf(FollowStep.WAITING, FollowStep.OUT_OF_REACH, FollowStep.OUT_OF_REACH, FollowStep.BOOTING, FollowStep.BACK),
            states.map { it.step },
        )
        assertTrue(states.last().done)
        assertFalse(states.last().noRestartSeen)
        with(FollowMachineWrite) {
            assertTrue(mismatch.showsLeaving())
            assertTrue(gone.showsLeaving())
        }
    }

    /** A missing name on every endpoint is a setup to fix, not a machine going away. */
    @Test
    fun aNameMissingOnEveryEndpointIsNoDeparture() {
        val kit = WriteKit()
        val follow = FollowMachineWrite(kit.sessions, kit.time, kit.seen, kit.time)
        val mismatch = Outcome.Failure(TalosFailure.ServerNameMismatch("talos.lan", listOf("10.0.0.2"), everyEndpoint = true))
        val state = follow.next(follow.start(MachineActionKind.REBOOT), mismatch)
        assertEquals(FollowStep.WAITING, state.step)
        assertFalse(state.seenLeaving)
        assertFalse(with(FollowMachineWrite) { mismatch.showsLeaving() })
    }

    @Test
    fun aShutdownEndsWhenTheMachineStaysOutOfReach() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.session.statusScript[node] = ArrayDeque(listOf(status(MachineStage.SHUTTING_DOWN), gone))
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time)
        val states = follow(kit.cluster.id, node, follow.start(MachineActionKind.SHUTDOWN)).toList()
        assertEquals(FollowStep.OFF, states.last().step)
        // Out of reach from the second poll, off once 30 seconds passed since.
        assertEquals(1 + 1 + 10, states.size)
    }

    @Test
    fun aRebootOutOfReachIsNeverOff() {
        val kit = WriteKit()
        val follow = FollowMachineWrite(kit.sessions, kit.time, kit.seen, kit.time)
        var state = follow.start(MachineActionKind.REBOOT)
        repeat(30) {
            state = follow.next(state, gone)
            kit.time.advanceBy(FollowMachineWrite.POLL)
        }
        assertEquals(FollowStep.OUT_OF_REACH, state.step)
    }

    @Test
    fun aMachineNeverSeenLeavingIsNoRestartSeenOnceLate() {
        val kit = WriteKit()
        val follow = FollowMachineWrite(kit.sessions, kit.time, kit.seen, kit.time)
        var state = follow.next(follow.start(MachineActionKind.REBOOT), running)
        assertEquals(FollowStep.WAITING, state.step)
        assertFalse(state.noRestartSeen)
        kit.time.advanceBy(10.minutes)
        state = follow.next(state, running)
        assertTrue(state.late)
        assertTrue(state.noRestartSeen)
        assertFalse(state.done)
    }

    @Test
    fun aMachineNotBackAfterTenMinutesIsLateAndStillFollowed() {
        val kit = WriteKit()
        val follow = FollowMachineWrite(kit.sessions, kit.time, kit.seen, kit.time)
        var state = follow.next(follow.start(MachineActionKind.REBOOT), status(MachineStage.REBOOTING))
        kit.time.advanceBy(10.minutes)
        state = follow.next(state, gone)
        assertTrue(state.late)
        assertFalse(state.done)
        assertFalse(state.noRestartSeen)
    }


    @Test
    fun aRefusedPollKeepsTheStepAndSaysWhy() {
        val kit = WriteKit()
        val follow = FollowMachineWrite(kit.sessions, kit.time, kit.seen, kit.time)
        val leaving = follow.next(follow.start(MachineActionKind.REBOOT), status(MachineStage.REBOOTING))
        val refused = follow.next(leaving, Outcome.Failure(TalosFailure.PermissionDenied("no")))
        assertEquals(FollowStep.LEAVING, refused.step)
        assertEquals(TalosFailure.PermissionDenied("no"), refused.failure)
    }

    /** Review L5: a machine half shut down can fail TLS before its port closes; after it left, any failure counts. */
    @Test
    fun aShutdownThatFailsOtherwiseAfterLeavingEndsOff() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        val tls = Outcome.Failure(TalosFailure.TlsVersionUnsupported(everyEndpoint = true))
        kit.session.statusScript[node] = ArrayDeque(listOf(status(MachineStage.SHUTTING_DOWN), tls))
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time)
        assertEquals(FollowStep.OFF, follow(kit.cluster.id, node, follow.start(MachineActionKind.SHUTDOWN)).toList().last().step)
    }

    /** Review L5: never seen leaving and never plainly out of reach: after the follow period it ends, and says it may be off. */
    @Test
    fun aShutdownThatOnlyEverFailsEndsMaybeOffInsteadOfPollingForever() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.session.statusScript[node] = ArrayDeque(listOf(Outcome.Failure(TalosFailure.Unauthenticated)))
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time)
        val last = follow(kit.cluster.id, node, follow.start(MachineActionKind.SHUTDOWN)).toList().last()
        assertEquals(FollowStep.MAYBE_OFF, last.step)
        assertTrue(last.done)
        assertTrue(testScheduler.currentTime >= FollowMachineWrite.LATE_AFTER.inWholeMilliseconds)
    }

    @Test
    fun aRebootThatOnlyEverFailsKeepsLooking() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        kit.session.statusScript[node] = ArrayDeque(listOf(Outcome.Failure(TalosFailure.Unauthenticated)))
        val follow = FollowMachineWrite(kit.sessions, testScheduler.timeSource, kit.seen, kit.time)
        val seen = follow(kit.cluster.id, node, follow.start(MachineActionKind.REBOOT)).take(400).toList()
        assertTrue(seen.none { it.done })
        assertTrue(seen.last().late)
    }
}
