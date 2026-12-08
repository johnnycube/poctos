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
    private val plan = PlanMachineWrite(kit.clusters, kit.sessions, kit.window, kit.log)

    @Test
    fun aRebootOfAWorkerIsHeldAndAsksNothingOfEtcd() = runTest {
        kit.openWindow()
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
        assertEquals(WriteFriction.Hold, ready.friction)
        assertEquals(false, ready.unusualHostname)
        assertEquals("homelab", ready.clusterName)
        assertNull(ready.etcd)
        assertNull(ready.currentVersion)
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.IDENTITY to WriteKit.worker.node), kit.session.calls)
    }

    @Test
    fun shutdownAndUpgradeNeedTheHostnameTyped() = runTest {
        kit.openWindow()
        for (action in listOf(MachineActionKind.SHUTDOWN, MachineActionKind.UPGRADE)) {
            val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker, action))
            assertEquals(WriteFriction.TypedHostname("talos-worker-1"), ready.friction)
        }
    }

    @Test
    fun anUpgradeShowsTheRunningRelease() = runTest {
        kit.openWindow()
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker, MachineActionKind.UPGRADE))
        assertEquals(Outcome.Success(Fixtures.version()), ready.currentVersion)
        assertEquals(
            listOf<Pair<TalosCall, String?>>(TalosCall.IDENTITY to WriteKit.worker.node, TalosCall.VERSION to WriteKit.worker.node),
            kit.session.calls,
        )
    }

    @Test
    fun aControlPlaneNodeSaysWhatRemainsOfEtcd() = runTest {
        kit.openWindow()
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.REBOOT))
        assertEquals(EtcdRisk.Remaining(voting = 3, remaining = 2, quorumLost = false), ready.etcd)
        assertEquals(
            listOf<Pair<TalosCall, String?>>(TalosCall.IDENTITY to WriteKit.controlPlane.node, TalosCall.ETCD_MEMBERS to WriteKit.controlPlane.node),
            kit.session.calls,
        )
    }

    @Test
    fun etcdRisksAreCountedFromTheVotingMembers() {
        val one = Fixtures.etcdMember(1u, "cp-1", "10.0.0.1")
        val two = Fixtures.etcdMember(2u, "cp-2", "10.0.0.2")
        val three = Fixtures.etcdMember(3u, "cp-3", "10.0.0.3")
        assertEquals(EtcdRisk.OnlyControlPlane, EtcdRisk.of(listOf(one)))
        assertEquals(EtcdRisk.OnlyControlPlane, EtcdRisk.of(listOf(one, two.copy(isLearner = true))))
        assertEquals(EtcdRisk.Remaining(2, 1, quorumLost = true), EtcdRisk.of(listOf(one, two)))
        assertEquals(EtcdRisk.Remaining(3, 2, quorumLost = false), EtcdRisk.of(listOf(one, two, three)))
    }

    @Test
    fun anUnreadableMemberListIsSaid() = runTest {
        kit.openWindow()
        kit.session.failures[TalosCall.ETCD_MEMBERS] = TalosFailure.Timeout
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.SHUTDOWN))
        assertEquals(EtcdRisk.Unreadable(TalosFailure.Timeout), ready.etcd)
    }

    /** Without a session the node cannot be asked who it is, so there is no sheet to confirm. */
    @Test
    fun aSessionThatDoesNotOpenGivesNoSheet() = runTest {
        kit.openWindow()
        kit.sessions.failures[kit.cluster.id] = TalosFailure.VaultLocked
        assertEquals(WritePlan.Failed(TalosFailure.VaultLocked), plan(kit.cluster.id, WriteKit.controlPlane, MachineActionKind.UPGRADE))
    }

    private fun nodeSays(node: String, identity: NodeIdentity) {
        kit.session.machines[node] = kit.session.machines.getValue(node).copy(identity = identity)
    }

    /** Review M1: the address discovery named now belongs to another machine; the typed name would not protect it. */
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
     * Review R2-1: discovery and the node both name it with its domain (`talos-worker-1.lan`), and that full name is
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

    /** Review L1: a node without a name could be confirmed by typing nothing. */
    @Test
    fun aNodeWithoutAHostnameGetsNoWrite() = runTest {
        kit.openWindow()
        nodeSays(WriteKit.worker.node, NodeIdentity("", MachineType.WORKER))
        val blank = WriteKit.worker.copy(hostname = "")
        assertEquals(WritePlan.OtherMachine(blank.node, "", ""), plan(kit.cluster.id, blank, MachineActionKind.SHUTDOWN))
    }

    @Test
    fun aNodeThatCannotSayWhoItIsGetsNoWrite() = runTest {
        kit.openWindow()
        kit.session.failures[TalosCall.IDENTITY] = TalosFailure.Timeout
        assertEquals(WritePlan.Unverified(TalosFailure.Timeout), plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
    }

    /** Review M1: discovery's type is not the node's. The node's answer decides the etcd warning and the target. */
    @Test
    fun aControlPlaneNodeThatDiscoveryCallsUnknownIsWarnedAboutAsOne() = runTest {
        kit.openWindow()
        // Discovery's type UNKNOWN reaches the screen as "not a control plane node"; the node itself says it is one.
        val shown = WriteKit.controlPlane.copy(controlPlane = false)
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, shown, MachineActionKind.REBOOT))
        assertEquals(true, ready.target.controlPlane)
        assertEquals(EtcdRisk.Remaining(voting = 3, remaining = 2, quorumLost = false), ready.etcd)
    }

    @Test
    fun aTypeTheNodeDoesNotNameCountsAsAControlPlaneNode() = runTest {
        kit.openWindow()
        nodeSays(WriteKit.worker.node, NodeIdentity("talos-worker-1", MachineType.UNKNOWN))
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
        assertEquals(true, ready.target.controlPlane)
        assertIs<EtcdRisk>(ready.etcd)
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
    fun anOperatorMayNotUpgrade() = runTest {
        val operator = WriteKit(TalosRole.OPERATOR)
        operator.openWindow()
        val planned = PlanMachineWrite(operator.clusters, operator.sessions, operator.window, operator.log)(
            operator.cluster.id,
            WriteKit.worker,
            MachineActionKind.UPGRADE,
        )
        assertEquals(WritePlan.NotAllowed(listOf("os:operator")), planned)
    }

    @Test
    fun withoutAWindowThereIsNoSheet() = runTest {
        assertEquals(WritePlan.RequiresWindow, plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
    }

    @Test
    fun anUnknownClusterFails() = runTest {
        assertEquals(WritePlan.Failed(TalosFailure.UnknownCluster(ClusterId("x"))), plan(ClusterId("x"), WriteKit.worker, MachineActionKind.REBOOT))
    }

    @Test
    fun aPreviousUnknownOutcomeIsNamed() = runTest {
        kit.openWindow()
        val at = Instant.parse("2026-12-08T14:02:00Z")
        kit.log.append(
            ActionLogEntry(at, "a1", kit.cluster.id, "homelab", listOf("os:admin"), WriteKit.worker.node, "talos-worker-1", MachineActionKind.REBOOT, null, ActionOutcome.STARTED, null),
        )
        val ready = assertIs<WritePlan.Ready>(plan(kit.cluster.id, WriteKit.worker, MachineActionKind.REBOOT))
        assertEquals("a1", ready.previousUnknown?.attempt)
    }
}
