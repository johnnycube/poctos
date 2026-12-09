package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.write.Confirmation
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Q67 beyond one write: a machine a sent write is taking away keeps answering as before while Talos drains it, so the
 * action log decides until it is seen back (review H1), and which etcd member a machine is comes from the member's
 * URLs before its name (review L1).
 */
class EtcdRiskTest {
    private val kit = WriteKit()
    private val plan = PlanMachineWrite(kit.clusters, kit.sessions, kit.window, kit.log, kit.time)
    private val send = SendMachineWrite(kit.clusters, kit.sessions, kit.window, kit.log, kit.time, kit.ids)
    private val cp2 = WriteTarget("10.20.0.12", "talos-cp-2", controlPlane = true)

    /** The reviewer's probe, which both writes passed: cp-1 is in its shutdown sequence and still answers as a voter. */
    @Test
    fun twoControlPlaneRebootsInARowAreNotBothSent() = runTest {
        kit.openWindow()
        rebootFirst()
        assertEquals(WritePlan.Refused(EtcdRisk.Remaining(voting = 3, remaining = 1)), plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
        assertEquals(WriteResult.NotSent(NotSentReason.ETCD_QUORUM), send(kit.cluster.id, cp2, MachineAction.Reboot, Confirmation.Held()))
        assertEquals(1, kit.session.writes.sent.size)
    }

    @Test
    fun theNextControlPlaneNodeMayGoOnceThePreviousIsBack() = runTest {
        kit.openWindow()
        rebootFirst()
        kit.time.advanceBy(3.minutes)
        kit.openWindow()
        etcdOfFirstChangedAt(kit.time.now() - 30.seconds)
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
        assertEquals(EtcdRisk.Remaining(voting = 3, remaining = 2), ready.etcd)
        assertIs<WriteResult.Accepted>(send(kit.cluster.id, ready.target, MachineAction.Reboot, Confirmation.Held()))
    }

    /** Draining: etcd has not stopped, so its health last changed before the write. */
    @Test
    fun anEtcdThatLastChangedBeforeTheWriteIsNotBack() = runTest {
        kit.openWindow()
        val sentAt = kit.time.now()
        rebootFirst()
        kit.time.advanceBy(2.minutes)
        kit.openWindow()
        etcdOfFirstChangedAt(sentAt - 1.seconds)
        assertIs<WritePlan.Refused>(plan(kit.cluster.id, cp2, MachineActionKind.REBOOT))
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
        machines["10.20.0.13"] = machines.getValue("10.20.0.13").copy(status = MachineStatus(MachineStage.SHUTTING_DOWN, false, emptyList()))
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

    // Which member the target is (review L1). Talos names a member by the short hostname; discovery shows the full one.

    private fun member(i: Int, name: String = "cp-$i", learner: Boolean = false) =
        EtcdMember(i.toULong(), name, learner, listOf("https://10.0.0.$i:2380"), listOf("https://10.0.0.$i:2379"))

    private fun led(i: Int): Outcome<EtcdMemberStatus> = Outcome.Success(Fixtures.etcdStatus(i.toULong(), 1UL))
    private val gone: Outcome<EtcdMemberStatus> = Outcome.Failure(TalosFailure.Unreachable("x"))
    private fun other(i: Int, status: Outcome<EtcdMemberStatus> = led(i)) = EtcdRisk.Other("10.0.0.$i", status, running = true, away = false)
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
        assertIs<WriteResult.Accepted>(send(kit.cluster.id, first.target, MachineAction.Reboot, Confirmation.Held()))
    }

    private fun etcdOfFirstChangedAt(at: Instant) {
        val node = WriteKit.controlPlane.node
        val machine = kit.session.machines.getValue(node)
        kit.session.machines[node] = machine.copy(services = machine.services.map { if (it.id == "etcd") it.copy(lastHealthChange = at) else it })
    }

    private suspend fun logRow(attempt: String, outcome: ActionOutcome) {
        kit.log.append(
            ActionLogEntry(
                at = kit.time.now(),
                attempt = attempt,
                cluster = kit.cluster.id,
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
