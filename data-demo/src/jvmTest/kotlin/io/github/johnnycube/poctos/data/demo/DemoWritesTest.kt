package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.write.EtcdRisk
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.FollowStep
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.ShownWrite
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** A write in the demo needs all that a real one needs, and then plays out over time, in memory. */
@OptIn(ExperimentalCoroutinesApi::class)
class DemoWritesTest {
    private val refused = WriteResult.NotSent(NotSentReason.TICKET_REFUSED)

    private suspend fun DemoKit.assertUntouched(what: String) {
        for (machine in DemoMachine.entries) {
            assertEquals(MachineStage.RUNNING, ownSession().machineStatus(machine.address).value().stage, "$what: ${machine.hostname}")
        }
    }

    @Test
    fun aTicketOfAnotherWindowDoesNothing() = runTest {
        val kit = DemoKit(this)
        val otherReauth = FakeReauth()
        val other = TestWriteAuthority(kit.time, verifier = otherReauth, clusters = kit.clusters)
        kit.openWindow()
        kit.openWindow(of = other, from = otherReauth)
        assertEquals(refused, kit.ownSession().writes.send(other.ticket(ClusterId.DEMO, kit.write(DemoMachine.WORKER_1))))
        kit.assertUntouched("another window")
    }

    @Test
    fun aTicketIsTakenOnce() = runTest {
        val kit = DemoKit(this)
        kit.openWindow()
        val ticket = kit.authority.ticket(ClusterId.DEMO, kit.write(DemoMachine.WORKER_1))
        assertIs<WriteResult.Accepted>(kit.ownSession().writes.send(ticket))
        advanceTimeBy(2.minutes)
        assertEquals(refused, kit.ownSession().writes.send(ticket))
        kit.assertUntouched("the used ticket")
    }

    /** It is spent all the same: the cluster it was for cannot use it afterwards. */
    @Test
    fun aTicketForAnotherClusterDoesNothing() = runTest {
        val kit = DemoKit(this)
        val lab = Fixtures.cluster("lab")
        kit.clusters.save(lab)
        kit.openWindow(lab.id)
        val ticket = kit.authority.ticket(lab.id, kit.write(DemoMachine.WORKER_1))
        assertEquals(refused, kit.ownSession().writes.send(ticket))
        assertNull(ticket.takeSend(), "the ticket is spent")
        kit.assertUntouched("another cluster")
    }

    @Test
    fun aMachineThatCannotBeNamedOrIsNoneIsRefused() = runTest {
        val kit = DemoKit(this)
        kit.openWindow()
        suspend fun send(node: String) =
            kit.ownSession().writes.send(kit.authority.ticket(ClusterId.DEMO, MachineWrite(node, MachineAction.Shutdown)))
        assertEquals(WriteResult.NotSent(NotSentReason.UNVERIFIED, TalosFailure.UnaskableNode), send("192.0.2.21,192.0.2.22"))
        assertIs<TalosFailure.NotFound>(assertIs<WriteResult.Refused>(send("192.0.2.99")).failure)
        kit.assertUntouched("no machine")
    }

    /** The window ends, the app locks or the ticket gets too old between the take and the act. */
    @Test
    fun aTicketThatNoLongerHoldsDoesNothing() = runTest {
        val kit = DemoKit(this)
        val session = kit.ownSession()
        for (end in listOf<() -> Unit>({ kit.authority.window.close(ClusterId.DEMO) }, { kit.authority.window.closeAll() })) {
            kit.openWindow()
            val ticket = kit.authority.ticket(ClusterId.DEMO, kit.write(DemoMachine.WORKER_1))
            val sending = async { session.writes.send(ticket) }
            runCurrent()
            end()
            assertEquals(WriteResult.NotSent(NotSentReason.LAPSED), sending.await())
        }
        kit.openWindow()
        val old = kit.authority.ticket(ClusterId.DEMO, kit.write(DemoMachine.WORKER_1))
        advanceTimeBy(WriteWindow.TICKET_LIFETIME + 1.seconds)
        assertIs<WriteResult.NotSent>(session.writes.send(old))
        kit.openWindow()
        val closing = async { session.writes.send(kit.authority.ticket(ClusterId.DEMO, kit.write(DemoMachine.WORKER_1))) }
        runCurrent()
        session.close()
        assertEquals(WriteResult.NotSent(NotSentReason.SESSION), closing.await())
        kit.assertUntouched("a lapsed ticket")
    }

    /** The steps before the ticket are the app's own, and the demo passes none by. */
    @Test
    fun theDemoNeedsTheWindowAndTheNameInFull() = runTest {
        val kit = DemoKit(this)
        assertEquals(WritePlan.RequiresWindow, kit.planned(DemoMachine.WORKER_1))
        assertEquals(WriteResult.NotSent(NotSentReason.NO_WINDOW), kit.confirmed(DemoMachine.WORKER_1, MachineAction.Reboot))
        kit.openWindow()
        val target = kit.target(DemoMachine.WORKER_1)
        for (typed in listOf("", "demo", "demo-worker-2", "Demo-worker-1")) {
            val shown = ShownWrite(ClusterId.DEMO, target, MachineActionKind.REBOOT)
            assertEquals(
                WriteResult.NotSent(NotSentReason.NOT_CONFIRMED),
                kit.send(ClusterId.DEMO, target, MachineAction.Reboot, Confirmation.Typed(typed, shown)),
                typed,
            )
        }
        kit.assertUntouched("no confirmation")
        assertIs<WriteResult.Accepted>(kit.confirmed(DemoMachine.WORKER_1, MachineAction.Reboot))
    }

    private fun DemoKit.following(machine: DemoMachine, action: MachineActionKind) =
        follow(ClusterId.DEMO, machine.address, follow.start(ClusterId.DEMO, machine.address, action))

    private fun List<FollowState>.steps() = map { it.step }.distinct()

    @Test
    fun aRebootLeavesIsAwayBootsAndIsBack() = runTest {
        val kit = DemoKit(this)
        // The one in trouble too: a restart mends it, or its follow would never end.
        for (machine in listOf(DemoMachine.WORKER_1, DemoMachine.WORKER_3, DemoMachine.CP_2)) {
            kit.openWindow()
            assertIs<WriteResult.Accepted>(kit.confirmed(machine, MachineAction.Reboot))
            assertEquals(
                listOf(FollowStep.LEAVING, FollowStep.OUT_OF_REACH, FollowStep.BOOTING, FollowStep.SETTLING, FollowStep.BACK),
                kit.following(machine, MachineActionKind.REBOOT).toList().steps(),
                machine.hostname,
            )
            assertTrue(kit.session().machineStatus(machine.address).value().ready)
        }
    }

    /** It is off for long enough that the follow says so, and the same follow sees it come back. */
    @Test
    fun aShutdownIsOffAndTheMachineStartsAgainByItself() = runTest {
        val kit = DemoKit(this)
        kit.openWindow()
        assertIs<WriteResult.Accepted>(kit.confirmed(DemoMachine.WORKER_2, MachineAction.Shutdown))
        val steps = kit.following(DemoMachine.WORKER_2, MachineActionKind.SHUTDOWN).onEach {
            if (it.step == FollowStep.OFF) assertIs<Outcome.Failure>(kit.session().version("demo-worker-2"))
        }.toList().steps()
        assertEquals(
            listOf(FollowStep.LEAVING, FollowStep.OUT_OF_REACH, FollowStep.OFF, FollowStep.BOOTING, FollowStep.SETTLING, FollowStep.BACK),
            steps,
        )
        assertTrue(kit.session().machineStatus("demo-worker-2").value().ready)
    }

    /** The machines are the process's, not the session's: a lock closes every session and stops no reboot. */
    @Test
    fun aLockInBetweenChangesNothingAboutTheReboot() = runTest {
        val kit = DemoKit(this)
        kit.openWindow()
        kit.confirmed(DemoMachine.WORKER_1, MachineAction.Reboot)
        advanceTimeBy(7.seconds)
        kit.authority.window.closeAll()
        kit.sessions.disposeAll()
        assertIs<Outcome.Failure>(kit.sessions.open(ClusterId.DEMO))
        kit.sessions.resume()
        assertIs<TalosFailure.Unreachable>(assertIs<Outcome.Failure>(kit.session().version("demo-worker-1")).failure)
        advanceTimeBy(15.seconds)
        assertEquals(MachineStage.BOOTING, kit.session().machineStatus("demo-worker-1").value().stage)
        assertEquals(WritePlan.RequiresWindow, kit.planned(DemoMachine.WORKER_1), "the lock ended the window")
    }

    @Test
    fun aMachineThatIsAwayTakesNoWrite() = runTest {
        val kit = DemoKit(this)
        kit.openWindow()
        kit.confirmed(DemoMachine.WORKER_1, MachineAction.Reboot)
        advanceTimeBy(8.seconds)
        assertIs<WritePlan.Unverified>(kit.planned(DemoMachine.WORKER_1))
        val sent = kit.ownSession().writes.send(kit.authority.ticket(ClusterId.DEMO, kit.write(DemoMachine.WORKER_1)))
        assertIs<TalosFailure.Unreachable>(assertIs<WriteResult.Refused>(sent).failure)
    }

    /** The app's own guard of the quorum, on the demo's etcd: one machine at a time, and the next one once the first is back. */
    @Test
    fun aSecondControlPlaneMachineWaitsForTheFirst() = runTest {
        val kit = DemoKit(this)
        kit.openWindow()
        assertEquals(EtcdRisk.Remaining(voting = 3, remaining = 2), assertIs<WritePlan.Ready>(kit.planned(DemoMachine.CP_1)).etcd)
        kit.confirmed(DemoMachine.CP_1, MachineAction.Reboot)
        val following = async { kit.following(DemoMachine.CP_1, MachineActionKind.REBOOT).toList() }
        advanceTimeBy(9.seconds)
        assertIs<WritePlan.Refused>(kit.planned(DemoMachine.CP_2))
        assertIs<WriteResult.NotSent>(kit.confirmed(DemoMachine.CP_2, MachineAction.Reboot))
        // The two others go on with a leader of their own.
        val others = listOf("demo-cp-2", "demo-cp-3").map { kit.session().etcdStatus(it).value() }
        assertEquals(setOf(DemoMachine.CP_2.etcdId), others.map { it.leaderId }.toSet())
        assertTrue(others.all { it.errors.isEmpty() })
        assertEquals(FollowStep.BACK, following.await().last().step)
        assertEquals(DemoMachine.CP_2.etcdId, kit.session().etcdStatus("demo-cp-1").value().leaderId, "the leader stays")
        kit.openWindow()
        assertIs<WritePlan.Ready>(kit.planned(DemoMachine.CP_2))
        assertIs<WriteResult.Accepted>(kit.confirmed(DemoMachine.CP_2, MachineAction.Reboot))
    }

    /** The app does not let it come to this; the demo's etcd is honest about it all the same. */
    @Test
    fun withoutTwoOfThreeThereIsNoLeader() = runTest {
        val machines = DemoMachines(SchedulerClock(this), testScheduler.timeSource)
        assertTrue(machines.act(DemoMachine.CP_1, MachineActionKind.SHUTDOWN))
        assertTrue(machines.act(DemoMachine.CP_2, MachineActionKind.SHUTDOWN))
        advanceTimeBy(10.seconds)
        val alone = checkNotNull(machines.etcd(DemoMachine.CP_3))
        assertEquals(0UL, alone.leaderId)
        assertTrue(alone.errors.isNotEmpty())
        assertEquals(DemoMachine.CP_1, machines.asked(null), "with no endpoint left the first one is asked, and does not answer")
        advanceTimeBy(4.minutes)
        assertTrue(checkNotNull(machines.etcd(DemoMachine.CP_3)).errors.isEmpty())
    }

    @Test
    fun etcdIsTheLastToComeUp() = runTest {
        val kit = DemoKit(this)
        kit.openWindow()
        kit.confirmed(DemoMachine.CP_3, MachineAction.Reboot)
        advanceTimeBy(21.seconds)
        assertIs<TalosFailure.Unreachable>(assertIs<Outcome.Failure>(kit.session().etcdStatus("demo-cp-3")).failure)
        assertEquals("Waiting", kit.session().services("demo-cp-3").value().single { it.id == "etcd" }.state)
        advanceTimeBy(10.seconds)
        val etcd = kit.session().services("demo-cp-3").value().single { it.id == "etcd" }
        val sent = kit.log.sentSince(kit.machine(DemoMachine.CP_3), kit.row.addedAt - 1.seconds).first()
        assertEquals("Running", etcd.state)
        assertTrue(checkNotNull(etcd.lastHealthChange) > sent.at, "a change since the write is what says that etcd is back")
    }

    /** One worker after another, and none disturbs the others. */
    @Test
    fun twoWorkersCanBeAwayAtOnce() = runTest {
        val kit = DemoKit(this)
        kit.openWindow()
        val both = listOf(DemoMachine.WORKER_1, DemoMachine.WORKER_2)
        both.forEach { launch { assertIs<WriteResult.Accepted>(kit.confirmed(it, MachineAction.Reboot)) } }
        advanceTimeBy(9.seconds)
        both.forEach { assertIs<Outcome.Failure>(kit.session().version(it.address)) }
        assertIs<Outcome.Success<*>>(kit.session().version("demo-worker-3"))
    }
}

internal suspend fun DemoKit.machine(machine: DemoMachine) = EtcdRisk.entriesOf(clusters, row).machine(target(machine))
