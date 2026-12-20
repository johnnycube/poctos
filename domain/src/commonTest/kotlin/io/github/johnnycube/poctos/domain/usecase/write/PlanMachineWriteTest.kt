package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.NodeIdentity
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.domain.write.WriteFriction
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Instant

class PlanMachineWriteTest {
    private val kit = WriteKit()
    private val plan = PlanMachineWrite(kit.clusters, kit.sessions, kit.window, kit.log, kit.seen, kit.time)

    @Test
    fun aRebootOfAWorkerAsksNothingOfEtcd() = runTest {
        kit.openWindow()
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
        assertEquals(WriteFriction.TypedHostname("talos-worker-1"), ready.friction)
        assertEquals(false, ready.unusualHostname)
        assertEquals("homelab", ready.clusterName)
        assertNull(ready.etcd)
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.IDENTITY to WriteKit.worker.node), kit.session.calls)
    }

    @Test
    fun everyWriteNeedsTheHostnameTyped() = runTest {
        kit.openWindow()
        for (kind in MachineActionKind.entries) {
            val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker, kind))
            assertEquals(WriteFriction.TypedHostname("talos-worker-1"), ready.friction, "$kind")
        }
    }

    @Test
    fun aControlPlaneNodeOfAHealthyClusterSaysWhatRemainsOfEtcd() = runTest {
        kit.openWindow()
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.REBOOT))
        assertEquals(EtcdRisk.Remaining(voting = 3, remaining = 2), ready.etcd)
        val cps = listOf("10.20.0.11", "10.20.0.12", "10.20.0.13")
        assertEquals(
            setOf<Pair<TalosCall, String?>>(
                TalosCall.IDENTITY to WriteKit.controlPlane.node,
                TalosCall.MEMBERS to WriteKit.controlPlane.node,
            ) +
                cps.map { TalosCall.ETCD_STATUS to it } + cps.drop(1).map { TalosCall.MACHINE_STATUS to it } +
                (TalosCall.ETCD_MEMBERS to WriteKit.controlPlane.node),
            kit.session.calls.toSet(),
        )
    }

    /** One of three members is down already; rebooting a second would leave one of three, below the quorum of two. */
    @Test
    fun aSecondControlPlaneNodeOfThreeIsRefusedWhileOneIsDown() = runTest {
        kit.openWindow()
        down("10.20.0.13")
        assertEquals(
            WritePlan.Refused(EtcdRisk.Remaining(voting = 3, remaining = 1)),
            plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.REBOOT),
        )
        // A member that answers without a leader does not count either: it is cut off, or in an election.
        kit.session.machines["10.20.0.13"] = kit.session.machines.getValue("10.20.0.13").copy(
            failures = emptyMap(),
            etcdStatus = Fixtures.etcdNoLeader(0x1a2b3c02uL),
        )
        assertEquals(
            WritePlan.Refused(EtcdRisk.Remaining(voting = 3, remaining = 1)),
            plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.SHUTDOWN),
        )
    }

    /** The node that is down already takes nothing more away: the other two keep the quorum. */
    @Test
    fun theControlPlaneNodeThatIsDownMayBeRebooted() = runTest {
        kit.openWindow()
        val third = WriteTarget("10.20.0.13", "talos-cp-3", controlPlane = true)
        kit.session.machines[third.node] = kit.session.machines.getValue(third.node).copy(
            failures = mapOf(TalosCall.ETCD_STATUS to TalosFailure.Server("Unavailable", "etcd is not running")),
        )
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, third, MachineActionKind.REBOOT))
        assertEquals(EtcdRisk.Remaining(voting = 3, remaining = 2), ready.etcd)
    }

    @Test
    fun theOnlyControlPlaneNodeIsRefused() = runTest {
        kit.openWindow()
        onlyFirstControlPlane()
        for (action in MachineActionKind.entries) {
            assertEquals(WritePlan.Refused(EtcdRisk.OnlyControlPlane), plan(kit.cluster.id, WriteKit.controlPlane, action))
        }
    }

    /**
     * A learner does not vote, so it neither counts towards the quorum nor makes it larger: two voters and a learner
     * that follows the leader still lose the quorum without one voter. Rebooting the learner takes no vote away.
     */
    @Test
    fun aLearnerIsNoVoter() = runTest {
        kit.openWindow()
        learner("10.20.0.13", 0x1a2b3c02uL)
        assertEquals(
            WritePlan.Refused(EtcdRisk.Remaining(voting = 2, remaining = 1)),
            plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.REBOOT),
        )
        val third = WriteTarget("10.20.0.13", "talos-cp-3", controlPlane = true)
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, third, MachineActionKind.REBOOT))
        assertEquals(EtcdRisk.Remaining(voting = 2, remaining = 2), ready.etcd)
    }

    /** A single voter beside a learner is still the only control plane node that counts. */
    @Test
    fun theOnlyVoterBesideALearnerIsTheOnlyControlPlane() = runTest {
        kit.openWindow()
        learner("10.20.0.12", 0x1a2b3c01uL)
        learner("10.20.0.13", 0x1a2b3c02uL)
        assertEquals(WritePlan.Refused(EtcdRisk.OnlyControlPlane), plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.REBOOT))
    }

    /** What remains cannot be counted, so nothing is offered to confirm. */
    @Test
    fun anUnreadableMemberListIsRefused() = runTest {
        kit.openWindow()
        kit.session.failures[TalosCall.ETCD_MEMBERS] = TalosFailure.Timeout
        assertEquals(
            WritePlan.Refused(EtcdRisk.Unreadable(TalosFailure.Timeout)),
            plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.SHUTDOWN),
        )
        kit.session.failures.clear()
        kit.session.failures[TalosCall.MEMBERS] = TalosFailure.Timeout
        assertEquals(
            WritePlan.Refused(EtcdRisk.Unreadable(TalosFailure.Timeout)),
            plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.REBOOT),
        )
    }

    /** The target cannot answer its member list, the next control plane node can. */
    @Test
    fun theMemberListComesFromAnotherNodeWhenTheTargetCannotSay() = runTest {
        kit.openWindow()
        kit.session.machines[WriteKit.controlPlane.node] = kit.session.machines.getValue(WriteKit.controlPlane.node).copy(
            failures = mapOf(TalosCall.ETCD_MEMBERS to TalosFailure.Timeout),
        )
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.REBOOT))
        assertEquals(EtcdRisk.Remaining(voting = 3, remaining = 2), ready.etcd)
    }

    private fun down(node: String) {
        kit.session.machines[node] = kit.session.machines.getValue(node).copy(
            failures = mapOf(
                TalosCall.ETCD_STATUS to TalosFailure.Unreachable("no route to host"),
                TalosCall.ETCD_MEMBERS to TalosFailure.Unreachable("no route to host"),
            ),
        )
    }

    private fun learner(node: String, id: ULong) {
        val machines = kit.session.machines
        machines.keys.toList().forEach { key ->
            val machine = machines.getValue(key)
            machines[key] = machine.copy(etcdMembers = machine.etcdMembers.map { if (it.id == id) it.copy(isLearner = true) else it })
        }
        machines[node] = machines.getValue(node).let { it.copy(etcdStatus = it.etcdStatus?.copy(isLearner = true)) }
    }

    private fun onlyFirstControlPlane() {
        val machines = kit.session.machines
        machines.remove("10.20.0.12")
        machines.remove("10.20.0.13")
        machines[WriteKit.controlPlane.node] =
            machines.getValue(WriteKit.controlPlane.node).let { it.copy(etcdMembers = it.etcdMembers.take(1)) }
    }

    /** Without a session the node cannot be asked who it is, so there is no sheet to confirm. */
    @Test
    fun aSessionThatDoesNotOpenGivesNoSheet() = runTest {
        kit.openWindow()
        kit.sessions.failures[kit.cluster.id] = TalosFailure.VaultLocked
        assertEquals(WritePlan.Failed(TalosFailure.VaultLocked), plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.SHUTDOWN))
    }

    private fun nodeSays(node: String, identity: NodeIdentity) {
        kit.session.machines[node] = kit.session.machines.getValue(node).copy(identity = identity)
    }

    /** The address discovery named now belongs to another machine; the typed name would not protect it. */
    @Test
    fun aNodeThatAnswersWithAnotherHostnameGetsNoWrite() = runTest {
        kit.openWindow()
        nodeSays(WriteKit.worker.node, NodeIdentity("talos-cp-1", MachineType.CONTROL_PLANE))
        for (action in MachineActionKind.entries) {
            assertEquals(
                WritePlan.OtherMachine(WriteKit.worker.node, "talos-worker-1", "talos-cp-1"),
                plan(kit.cluster.id, WriteKit.worker, action),
            )
        }
    }

    /**
     * Discovery and the node both name it with its domain (`talos-worker-1.lan`), and that full name is
     * compared exactly. The same hostname in another domain is another machine; a prefix is not a match.
     */
    @Test
    fun theFullNameWithItsDomainIsComparedExactly() = runTest {
        kit.openWindow()
        val shown = WriteKit.worker.copy(hostname = "talos-worker-1.lan")
        nodeSays(shown.node, NodeIdentity("talos-worker-1.lan", MachineType.WORKER))
        assertEquals(shown, assertIs<WritePlan.Ready>(plan(kit.cluster.id, shown, MachineActionKind.SHUTDOWN)).target)
        nodeSays(shown.node, NodeIdentity("talos-worker-1.fritz.box", MachineType.WORKER))
        assertEquals(
            WritePlan.OtherMachine(shown.node, "talos-worker-1.lan", "talos-worker-1.fritz.box"),
            plan(kit.cluster.id, shown, MachineActionKind.SHUTDOWN),
        )
        nodeSays(shown.node, NodeIdentity("talos-worker-1", MachineType.WORKER))
        assertEquals(
            WritePlan.OtherMachine(shown.node, "talos-worker-1.lan", "talos-worker-1"),
            plan(kit.cluster.id, shown, MachineActionKind.SHUTDOWN),
        )
    }

    /** A node without a name could be confirmed by typing nothing. */
    @Test
    fun aNodeWithoutAHostnameGetsNoWrite() = runTest {
        kit.openWindow()
        nodeSays(WriteKit.worker.node, NodeIdentity("", MachineType.WORKER))
        val blank = WriteKit.worker.copy(hostname = "")
        for (action in MachineActionKind.entries) {
            assertEquals(WritePlan.OtherMachine(blank.node, "", ""), plan(kit.cluster.id, blank, action), "$action")
        }
    }

    @Test
    fun aNodeThatCannotSayWhoItIsGetsNoWrite() = runTest {
        kit.openWindow()
        kit.session.failures[TalosCall.IDENTITY] = TalosFailure.Timeout
        assertEquals(WritePlan.Unverified(TalosFailure.Timeout), plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
    }

    /** Discovery's type is not the node's. The node's answer decides the etcd warning and the target. */
    @Test
    fun aControlPlaneNodeThatDiscoveryCallsUnknownIsWarnedAboutAsOne() = runTest {
        kit.openWindow()
        // Discovery's type UNKNOWN reaches the screen as "not a control plane node"; the node itself says it is one.
        val shown = WriteKit.controlPlane.copy(controlPlane = false)
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, shown, MachineActionKind.REBOOT))
        assertEquals(true, ready.target.controlPlane)
        assertEquals(EtcdRisk.Remaining(voting = 3, remaining = 2), ready.etcd)
    }

    @Test
    fun aTypeTheNodeDoesNotNameCountsAsAControlPlaneNode() = runTest {
        kit.openWindow()
        nodeSays(WriteKit.worker.node, NodeIdentity("talos-worker-1", MachineType.UNKNOWN))
        // It answers no etcd status and no member carries its address or name: which member it is, if any, is not
        // known for certain, so nothing is counted.
        val refused = assertIs<WritePlan.Refused>(plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
        assertIs<EtcdRisk.Unreadable>(refused.risk)
    }

    @Test
    fun aHostnameBeyondPlainAsciiIsFlagged() = runTest {
        kit.openWindow()
        val lookalike = "talos-w\u043erker-1"
        nodeSays(WriteKit.worker.node, NodeIdentity(lookalike, MachineType.WORKER))
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker.copy(hostname = lookalike), MachineActionKind.SHUTDOWN))
        assertEquals(true, ready.unusualHostname)
        assertEquals(WriteFriction.TypedHostname(lookalike), ready.friction)
    }

    @Test
    fun aReaderMayNotReboot() = runTest {
        val reader = WriteKit(TalosRole.READER)
        reader.openWindow()
        val planned = PlanMachineWrite(reader.clusters, reader.sessions, reader.window, reader.log, reader.seen, reader.time)(
            reader.cluster.id,
            WriteKit.worker,
            MachineActionKind.REBOOT,
        )
        assertEquals(WritePlan.NotAllowed(listOf("os:reader")), planned)
    }

    @Test
    fun withoutAWindowThereIsNoSheet() = runTest {
        assertEquals(WritePlan.RequiresWindow, plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
    }

    @Test
    fun anUnknownClusterFails() = runTest {
        assertEquals(
            WritePlan.Failed(TalosFailure.UnknownCluster(ClusterId("x"))),
            plan(ClusterId("x"), WriteKit.worker, MachineActionKind.REBOOT),
        )
    }

    @Test
    fun aPreviousUnknownOutcomeIsNamed() = runTest {
        kit.openWindow()
        val at = Instant.parse("2026-12-08T14:02:00Z")
        kit.log.append(
            ActionLogEntry(
                at, "a1", kit.cluster.id, "homelab",
                listOf(
                    "os:admin",
                ),
                WriteKit.worker.node, "talos-worker-1", MachineActionKind.REBOOT, ActionOutcome.STARTED, null,
            ),
        )
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
        assertEquals("a1", ready.previousUnknown?.attempt)
    }
}
