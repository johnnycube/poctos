package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.model.ServiceStatus
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Etcd's quorum beyond one write: a machine a sent write is taking away keeps answering as before while Talos drains it, so the
 * action log decides until it is seen back, and which etcd member a machine is comes from the member's
 * URLs before its name.
 */
class EtcdRiskTest {
    private companion object {
        /** Go's zero time, which Talos reports as the last health change of a service that has not started. */
        val ZERO_TIME: Instant = Instant.parse("0001-01-01T00:00:00Z")
    }

    private val kit = WriteKit()
    private val plan = PlanMachineWrite(kit.clusters, kit.sessions, kit.window, kit.log, kit.seen, kit.time)
    private val send = kit.send()
    private val cp2 = WriteTarget("10.20.0.12", "talos-cp-2", controlPlane = true)

    /** Both writes once passed here: cp-1 is in its shutdown sequence and still answers as a voter. */
    @Test
    fun twoControlPlaneRebootsInARowAreNotBothSent() = runTest {
        kit.openWindow()
        rebootFirst()
        assertEquals(WritePlan.Refused(EtcdRisk.Remaining(voting = 3, remaining = 1)), plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
        assertEquals(
            WriteResult.NotSent(NotSentReason.ETCD_QUORUM),
            send(kit.cluster.id, cp2, MachineAction.Reboot, typed(kit.cluster.id, cp2, MachineAction.Reboot)),
        )
        assertEquals(1, kit.session.writes.sent.size)
    }

    /**
     * The restart as measured on Talos 1.14.7 in docker (9 December 2026), polled through the plan of the
     * next write. cp-1 counts as back only at the end: seen leaving, then running and ready with a healthy etcd whose
     * health changed after the write.
     */
    @Test
    fun theNextControlPlaneNodeMayGoOnlyOnceThePreviousIsBack() = runTest {
        kit.openWindow()
        rebootFirst()
        val boot = Instant.parse("2026-12-05T08:00:00Z")
        val steps = listOf(
            // Shutting down: etcd still running and healthy, with the old boot's change; ready.
            Step(MachineStage.SHUTTING_DOWN, ready = true, etcd = etcd("Running", ServiceHealth.HEALTHY, boot)),
            // Out of reach.
            Step(null, ready = false, etcd = null),
            // Booting: etcd waiting, with Go's zero time.
            Step(MachineStage.BOOTING, ready = false, etcd = etcd("Waiting", ServiceHealth.UNKNOWN, ZERO_TIME)),
            Step(MachineStage.RUNNING, ready = false, etcd = etcd("Running", ServiceHealth.UNKNOWN, null)),
            Step(MachineStage.RUNNING, ready = false, etcd = etcd("Running", ServiceHealth.HEALTHY, null)),
            Step(MachineStage.RUNNING, ready = true, etcd = etcd("Running", ServiceHealth.HEALTHY, null)),
        )
        for ((index, step) in steps.withIndex()) {
            kit.time.advanceBy(10.seconds)
            kit.openWindow()
            firstIs(step)
            val planned = plan(kit.cluster.id, cp2, MachineActionKind.REBOOT)
            if (index < steps.lastIndex) {
                assertIs<WritePlan.Refused>(planned, "step $index")
            } else {
                assertEquals(EtcdRisk.Remaining(voting = 3, remaining = 2), assertIs<WritePlan.Ready>(planned).etcd)
            }
        }
    }

    /** A health flap while the node drains: a fresh change, the old boot, never seen leaving. Still away. */
    @Test
    fun aFreshHealthChangeWithoutADepartureIsNotBack() = runTest {
        kit.openWindow()
        rebootFirst()
        kit.time.advanceBy(2.minutes)
        kit.openWindow()
        firstIs(Step(MachineStage.RUNNING, ready = true, etcd = etcd("Running", ServiceHealth.HEALTHY, kit.time.now() - 30.seconds)))
        assertIs<WritePlan.Refused>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
    }

    /** Go's zero time, as Talos reports a service that has not started, is no change at all. */
    @Test
    fun aZeroHealthChangeIsNotBack() = runTest {
        kit.openWindow()
        rebootFirst()
        kit.time.advanceBy(2.minutes)
        kit.openWindow()
        kit.seen.record(kit.cluster.id, WriteKit.controlPlane.node, kit.time.now() - 1.minutes)
        firstIs(Step(MachineStage.RUNNING, ready = true, etcd = etcd("Running", ServiceHealth.HEALTHY, ZERO_TIME)))
        assertIs<WritePlan.Refused>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
        firstIs(Step(MachineStage.RUNNING, ready = true, etcd = etcd("Running", ServiceHealth.HEALTHY, kit.time.now() - 30.seconds)))
        assertIs<WritePlan.Ready>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
    }

    /** Draining: etcd has not stopped, so its health last changed before the write; a departure seen does not change that. */
    @Test
    fun anEtcdThatLastChangedBeforeTheWriteIsNotBack() = runTest {
        kit.openWindow()
        val sentAt = kit.time.now()
        rebootFirst()
        kit.time.advanceBy(2.minutes)
        kit.openWindow()
        kit.seen.record(kit.cluster.id, WriteKit.controlPlane.node, kit.time.now() - 1.minutes)
        firstIs(Step(MachineStage.RUNNING, ready = true, etcd = etcd("Running", ServiceHealth.HEALTHY, sentAt - 1.seconds)))
        assertIs<WritePlan.Refused>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
    }

    /** The follower of the first write saw it leave: that is the departure the plan of the next one needs. */
    @Test
    fun theFollowerRecordsTheDeparture() = runTest {
        kit.openWindow()
        rebootFirst()
        kit.time.advanceBy(10.seconds)
        val follow = FollowMachineWrite(kit.sessions, kit.time, kit.seen, kit.time, kit.holds)
        kit.session.statusScript[WriteKit.controlPlane.node] =
            ArrayDeque(listOf(Outcome.Success(MachineStatus(MachineStage.REBOOTING, false, emptyList()))))
        follow(kit.cluster.id, WriteKit.controlPlane.node, follow.start(MachineActionKind.REBOOT)).first()
        kit.session.statusScript.remove(WriteKit.controlPlane.node)
        kit.time.advanceBy(2.minutes)
        kit.openWindow()
        firstIs(Step(MachineStage.RUNNING, ready = true, etcd = etcd("Running", ServiceHealth.HEALTHY, kit.time.now() - 30.seconds)))
        assertIs<WritePlan.Ready>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
    }

    /** The follower has not called the machine back yet, so neither does the judgement; once it did, or stopped, it may. */
    @Test
    fun aMachineTheFollowerStillWatchesIsNotBack() = runTest {
        for (stays in listOf(true, false)) {
            kit.openWindow()
            kit.time.advanceBy(EtcdRisk.AWAY_FOR)
            kit.openWindow()
            rebootFirst()
            val node = WriteKit.controlPlane.node
            val follow = FollowMachineWrite(kit.sessions, kit.time, kit.seen, kit.time, kit.holds)
            val leaving = Outcome.Success(MachineStatus(MachineStage.REBOOTING, false, emptyList()))
            kit.time.advanceBy(10.seconds)
            kit.session.statusScript[node] = ArrayDeque(listOf(leaving, Outcome.Success(Fixtures.runningStatus())))
            val states = follow(kit.cluster.id, node, follow.start(MachineActionKind.REBOOT))
            val last = states.take(2).toList().last()
            assertEquals(FollowStep.SETTLING, last.step)
            firstIs(Step(MachineStage.RUNNING, ready = true, etcd = etcd("Running", ServiceHealth.HEALTHY, null)))
            assertIs<WritePlan.Refused>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
            if (stays) {
                repeat(5) {
                    kit.time.advanceBy(FollowMachineWrite.POLL)
                    follow(kit.cluster.id, node, last).first()
                }
                assertIs<WritePlan.Refused>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT), "each look after a pause starts again")
            }
            kit.time.advanceBy(FollowMachineWrite.READY_FOR)
            assertIs<WritePlan.Ready>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
            kit.session.statusScript.remove(node)
        }
    }

    /** A second follower that never saw the machine leave does not take the first one's mark away. */
    @Test
    fun oneFollowerThatStillWatchesIsEnough() = runTest {
        val node = WriteKit.worker.node
        val follow = FollowMachineWrite(kit.sessions, kit.time, kit.seen, kit.time, kit.holds)
        val leaving = Outcome.Success(MachineStatus(MachineStage.REBOOTING, false, emptyList()))
        kit.session.statusScript[node] = ArrayDeque(listOf(leaving, Outcome.Success(Fixtures.runningStatus())))
        follow(kit.cluster.id, node, follow.start(MachineActionKind.REBOOT)).take(2).toList()
        follow(kit.cluster.id, node, follow.start(MachineActionKind.REBOOT)).take(1).toList()
        assertTrue(kit.seen.isSettling(setOf(kit.cluster.id), setOf(node)))
        kit.time.advanceBy(FollowMachineWrite.READY_FOR)
        assertFalse(kit.seen.isSettling(setOf(kit.cluster.id), setOf(node)))
    }

    @Test
    fun aWriteOlderThanTheHorizonHoldsNothingBack() = runTest {
        kit.openWindow()
        rebootFirst()
        kit.time.advanceBy(EtcdRisk.AWAY_FOR - 1.seconds)
        kit.openWindow()
        assertIs<WritePlan.Refused>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
        kit.time.advanceBy(1.seconds)
        assertIs<WritePlan.Ready>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
    }

    @Test
    fun aWriteWhoseOutcomeIsUnknownHoldsItsMachineBack() = runTest {
        kit.openWindow()
        logRow("a", ActionOutcome.STARTED)
        assertEquals(WritePlan.Refused(EtcdRisk.Remaining(voting = 3, remaining = 1)), plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
    }

    /** A later refused attempt does not hide the accepted reboot before it. */
    @Test
    fun aLaterRefusedAttemptDoesNotHideTheAcceptedOne() = runTest {
        kit.openWindow()
        logRow("a", ActionOutcome.STARTED)
        logRow("a", ActionOutcome.ACCEPTED)
        assertIs<WritePlan.Refused>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
        kit.time.advanceBy(1.minutes)
        kit.openWindow()
        logRow("b", ActionOutcome.STARTED)
        logRow("b", ActionOutcome.REFUSED)
        // cp-1 is still on its way out and answers as a voter with a leader: still not counted.
        assertEquals(WritePlan.Refused(EtcdRisk.Remaining(voting = 3, remaining = 1)), plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
    }

    /** A write through another entry of the same cluster, with its CA, is seen; one of another cluster is not. */
    @Test
    fun aWriteThroughAnotherEntryOfTheSameClusterIsSeen() = runTest {
        kit.openWindow()
        kit.clusters.save(kit.cluster.copy(id = ClusterId("other-cluster"), caFingerprint = CaFingerprint("ff".repeat(32))))
        logRow("a", ActionOutcome.STARTED, ClusterId("other-cluster"))
        assertIs<WritePlan.Ready>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
        kit.clusters.save(kit.cluster.copy(id = ClusterId("lab-again"), name = "homelab again"))
        logRow("b", ActionOutcome.STARTED, ClusterId("lab-again"))
        assertEquals(WritePlan.Refused(EtcdRisk.Remaining(voting = 3, remaining = 1)), plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
    }

    @Test
    fun aWriteTalosRefusedHoldsNothingBack() = runTest {
        kit.openWindow()
        logRow("a", ActionOutcome.STARTED)
        logRow("a", ActionOutcome.REFUSED)
        assertIs<WritePlan.Ready>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
    }

    @Test
    fun aControlPlaneNodeThatIsNotRunningDoesNotCount() = runTest {
        kit.openWindow()
        val machines = kit.session.machines
        machines["10.20.0.13"] =
            machines.getValue("10.20.0.13").copy(status = MachineStatus(MachineStage.SHUTTING_DOWN, false, emptyList()))
        assertEquals(
            WritePlan.Refused(EtcdRisk.Remaining(voting = 3, remaining = 1)),
            plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.REBOOT),
        )
    }

    @Test
    fun aControlPlaneNodeWhoseStatusFailsDoesNotCount() = runTest {
        kit.openWindow()
        kit.session.statusScript["10.20.0.13"] = ArrayDeque(listOf(Outcome.Failure(TalosFailure.Timeout)))
        assertIs<WritePlan.Refused>(plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.REBOOT))
    }

    // Which member the target is. Talos names a member by the short hostname; discovery shows the full one.

    private fun member(i: Int, name: String = "cp-$i", learner: Boolean = false) =
        EtcdMember(i.toULong(), name, learner, listOf("https://10.0.0.$i:2380"), listOf("https://10.0.0.$i:2379"))

    private fun led(i: Int): Outcome<EtcdMemberStatus> = Outcome.Success(Fixtures.etcdStatus(i.toULong(), 1UL))
    private val gone: Outcome<EtcdMemberStatus> = Outcome.Failure(TalosFailure.Unreachable("x"))
    private fun other(
        i: Int,
        status: Outcome<EtcdMemberStatus> = led(i),
    ) = EtcdRisk.Other("10.0.0.$i", status, running = true, away = false)
    private val three = (1..3).map { member(it) }

    @Test
    fun aTargetWhoseStatusFailsIsFoundByItsAddressInTheMemberUrls() {
        val fqdn = WriteTarget("10.0.0.1", "cp-1.lab.example", controlPlane = true)
        // Its status also answered under a second address, as another node of discovery: it is still not counted.
        val others = listOf(other(1).copy(node = "10.9.0.1"), other(2), other(3, gone))
        assertEquals(EtcdRisk.Remaining(3, 1), EtcdRisk.judge(fqdn, emptyList(), three, gone, others))
    }

    @Test
    fun aRenamedNodeIsFoundByItsAddressThoughEtcdKeepsTheOldName() {
        val renamed = WriteTarget("10.0.0.1", "new-name", controlPlane = true)
        val others = listOf(other(1).copy(node = "10.9.0.1"), other(2), other(3, gone))
        assertEquals(EtcdRisk.Remaining(3, 1), EtcdRisk.judge(renamed, emptyList(), three, gone, others))
    }

    @Test
    fun theAddressMayBeOneOfDiscoverysOthers() {
        val target = WriteTarget("cp-1.lab.example", "other-name", controlPlane = true)
        val others = listOf(other(1).copy(node = "10.9.0.1"), other(2), other(3, gone))
        assertEquals(EtcdRisk.Remaining(3, 1), EtcdRisk.judge(target, listOf("10.0.0.1"), three, gone, others))
    }

    @Test
    fun withoutUrlsTheShortNameIsTheFallback() {
        val bare = three.map { it.copy(peerUrls = emptyList(), clientUrls = emptyList()) }
        val fqdn = WriteTarget("10.8.0.1", "CP-1.lab.example", controlPlane = true)
        val others = listOf(other(1).copy(node = "10.9.0.1"), other(2), other(3, gone))
        assertEquals(EtcdRisk.Remaining(3, 1), EtcdRisk.judge(fqdn, emptyList(), bare, gone, others))
    }

    @Test
    fun aTargetWhoseMemberIsNotKnownForCertainIsUnreadable() {
        val renamed = WriteTarget("10.8.0.1", "new-name", controlPlane = true)
        val others = listOf(other(1).copy(node = "10.9.0.1"), other(2), other(3))
        assertEquals(EtcdRisk.Unreadable(TalosFailure.Unreachable("x")), EtcdRisk.judge(renamed, emptyList(), three, gone, others))
        // Two members of the same short name: neither is certain.
        val twins = three + member(4, name = "cp-1.other")
        val fqdn = WriteTarget("10.8.0.1", "cp-1.lab.example", controlPlane = true)
        assertIs<EtcdRisk.Unreadable>(EtcdRisk.judge(fqdn, emptyList(), twins, gone, others))
    }

    @Test
    fun itsOwnStatusNamesTheTargetWhateverTheList() {
        val renamed = WriteTarget("10.8.0.1", "new-name", controlPlane = true)
        val others = listOf(other(2), other(3))
        assertEquals(EtcdRisk.Remaining(3, 2), EtcdRisk.judge(renamed, emptyList(), three, led(1), others))
    }

    @Test
    fun awayAndStoppedMachinesDoNotCount() {
        val target = WriteTarget("10.0.0.1", "cp-1", controlPlane = true)
        val others = listOf(other(2).copy(away = true), other(3).copy(running = false))
        assertEquals(EtcdRisk.Remaining(3, 0), EtcdRisk.judge(target, emptyList(), three, led(1), others))
    }

    @Test
    fun urlHostsAreTheBareAddress() {
        assertEquals("10.5.0.2", EtcdMember.urlHost("https://10.5.0.2:2380"))
        assertEquals("fd00::2", EtcdMember.urlHost("https://[FD00::2]:2380"))
        assertEquals("cp-1.lan", EtcdMember.urlHost("https://cp-1.lan"))
        assertEquals(null, EtcdMember.urlHost("https://"))
    }

    private suspend fun rebootFirst() {
        val first = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.REBOOT))
        val confirmation = typed(kit.cluster.id, first.target, MachineAction.Reboot)
        assertIs<WriteResult.Accepted>(send(kit.cluster.id, first.target, MachineAction.Reboot, confirmation))
    }

    /** What cp-1 answers at one step of its restart: [stage] null is out of reach; a null change in [etcd] is now. */
    private data class Step(val stage: MachineStage?, val ready: Boolean, val etcd: ServiceStatus?)

    private fun etcd(state: String, health: ServiceHealth, changed: Instant?) =
        ServiceStatus("etcd", state, health, "", changed ?: Instant.DISTANT_PAST)

    private fun firstIs(step: Step) {
        val node = WriteKit.controlPlane.node
        val machine = kit.session.machines.getValue(node)
        val unreachable = TalosFailure.Unreachable("connection refused")
        kit.session.machines[node] = if (step.stage == null) {
            machine.copy(failures = TalosCall.entries.associateWith { unreachable })
        } else {
            val etcd = step.etcd?.let {
                if (it.lastHealthChange ==
                    Instant.DISTANT_PAST
                ) {
                    it.copy(lastHealthChange = kit.time.now() - 5.seconds)
                } else {
                    it
                }
            }
            machine.copy(
                failures = emptyMap(),
                status = MachineStatus(step.stage, step.ready, emptyList()),
                services = machine.services.filter { it.id != "etcd" } + listOfNotNull(etcd),
            )
        }
    }

    private suspend fun logRow(attempt: String, outcome: ActionOutcome, cluster: ClusterId = kit.cluster.id) {
        kit.log.append(
            ActionLogEntry(
                at = kit.time.now(),
                attempt = attempt,
                cluster = cluster,
                clusterName = kit.cluster.name,
                roles = listOf("os:admin"),
                node = WriteKit.controlPlane.node,
                hostname = WriteKit.controlPlane.hostname,
                action = MachineActionKind.REBOOT,
                outcome = outcome,
                detail = null,
            ),
        )
    }
}
