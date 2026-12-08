package io.github.johnnycube.poctos.domain.status

import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ClusterHealthTest {
    private val cps = (1..3).map { Fixtures.member("cp-$it", "10.0.0.$it", MachineType.CONTROL_PLANE) }
    private val worker = Fixtures.member("worker-1", "10.0.0.21")
    private val members = cps + worker
    private val etcdMembers = cps.mapIndexed { index, cp -> Fixtures.etcdMember((index + 1).toULong(), cp.hostname, cp.node) }

    private val ready = Outcome.Success(HealthVerdict(HealthState.HEALTHY))
    private fun allReady(): Map<String, Outcome<HealthVerdict>> = members.associate { it.node to ready }
    private fun etcdHealthy(): Map<String, Outcome<EtcdMemberStatus>> =
        cps.mapIndexed { index, cp -> cp.node to Outcome.Success(Fixtures.etcdStatus((index + 1).toULong(), 1UL)) }.toMap()

    private fun report(
        machines: Map<String, Outcome<HealthVerdict>> = allReady(),
        etcd: Map<String, Outcome<EtcdMemberStatus>> = etcdHealthy(),
        list: Pair<ClusterMember, Outcome<List<EtcdMember>>>? = cps[0] to Outcome.Success(etcdMembers),
    ) = ClusterHealth.of(members, machines, etcd, list)

    @Test
    fun aHealthyClusterSaysSo() {
        val health = report()
        assertEquals(HealthState.HEALTHY, health.state)
        assertEquals(emptyList(), health.findings)
        assertEquals(4, health.ready)
        assertEquals(3 to 3, health.etcdHealthy to health.etcdVoting)
    }

    @Test
    fun aMachineThatIsNotReadyIsAFinding() {
        val verdict = HealthVerdict(HealthState.WARNING, "nodeReady: kubelet is not healthy")
        val health = report(machines = allReady() + (worker.node to Outcome.Success(verdict)))
        assertEquals(listOf<HealthFinding>(HealthFinding.MachineNotReady("worker-1", verdict)), health.findings)
        assertEquals(HealthState.WARNING, health.state)
    }

    @Test
    fun aMachineOutOfReachIsAFindingAndItsEtcdIsNotSaidTwice() {
        val down = Outcome.Failure(TalosFailure.Unreachable("connection refused"))
        val health = report(machines = allReady() + (cps[2].node to down), etcd = etcdHealthy() + (cps[2].node to down))
        assertEquals(listOf<HealthFinding>(HealthFinding.MachineUnreachable("cp-3", down.failure)), health.findings)
        assertEquals(HealthState.UNKNOWN, health.state)
        // Two of three members still make a quorum.
        assertEquals(2 to 3, health.etcdHealthy to health.etcdVoting)
    }

    @Test
    fun anEtcdMemberWithAnAlarmIsAFinding() {
        val alarm = Outcome.Success(Fixtures.etcdStatus(2UL, 1UL, errors = listOf("NOSPACE")))
        val health = report(etcd = etcdHealthy() + (cps[1].node to alarm))
        assertEquals(
            listOf<HealthFinding>(HealthFinding.EtcdNotHealthy("cp-2", HealthVerdict(HealthState.WARNING, "NOSPACE"))),
            health.findings,
        )
    }

    /** `os:reader` may not be allowed to ask: the part says so and the cluster is not called healthy. */
    @Test
    fun aPartThatCannotBeAskedIsNotHealthy() {
        val refused = Outcome.Failure(TalosFailure.PermissionDenied("not authorized"))
        val health = report(etcd = cps.associate { it.node to refused }, list = cps[0] to refused)
        assertEquals(HealthState.UNKNOWN, health.state)
        assertEquals(4, health.findings.size)
        assertTrue(health.findings.all { it.state == HealthState.UNKNOWN })
        assertTrue(health.findings.last() is HealthFinding.EtcdMembersNotAsked)
    }

    @Test
    fun aQuorumLostIsAFailure() {
        val down = Outcome.Failure(TalosFailure.Timeout)
        val machines = allReady() + (cps[1].node to down) + (cps[2].node to down)
        val etcd = etcdHealthy() + (cps[1].node to down) + (cps[2].node to down)
        val health = report(machines = machines, etcd = etcd)
        assertEquals(HealthFinding.EtcdQuorumLost(healthy = 1, voting = 3), health.findings.first())
        assertEquals(2, (health.findings.first() as HealthFinding.EtcdQuorumLost).needed)
        assertEquals(HealthState.FAILED, health.state)
    }

    /** It never waits for the slowest machine: what answered is judged now, the rest is counted as asked. */
    @Test
    fun oneMachineStillAskedDoesNotHoldBackTheOthers() {
        val verdict = HealthVerdict(HealthState.WARNING, "nodeReady: kubelet is not healthy")
        val machines = allReady() - cps[2].node + (worker.node to Outcome.Success(verdict))
        val health = report(machines = machines, etcd = etcdHealthy() - cps[2].node)
        assertEquals(1, health.asking)
        assertEquals(listOf<HealthFinding>(HealthFinding.MachineNotReady("worker-1", verdict)), health.findings)
        // Not counted while a control plane node has not answered: it may be slow, not lost.
        assertTrue(health.findings.none { it is HealthFinding.EtcdQuorumLost })
    }

    @Test
    fun whileEverythingIsAskedTheClusterIsProgressing() {
        val health = report(machines = emptyMap(), etcd = emptyMap(), list = null)
        assertEquals(HealthState.PROGRESSING, health.state)
        assertEquals(5, health.asking)
    }

    @Test
    fun aClusterWithoutControlPlaneNodesAsksNoEtcd() {
        val workers = listOf(worker)
        val health = ClusterHealth.of(workers, mapOf(worker.node to ready), emptyMap(), null)
        assertEquals(HealthState.HEALTHY, health.state)
        assertEquals(null, health.etcdVoting)
    }

    @Test
    fun aMachineThatRefusedIsAFailure() {
        val refused = Outcome.Failure(TalosFailure.Server("INTERNAL", "boom"))
        val health = report(machines = allReady() + (worker.node to refused))
        assertEquals(listOf<HealthFinding>(HealthFinding.MachineNotAsked("worker-1", refused.failure)), health.findings)
        assertEquals(HealthState.FAILED, health.state)
    }

    @Test
    fun findingsComeMostUrgentFirst() {
        val warning = HealthVerdict(HealthState.WARNING, "nodeReady")
        val failed = Outcome.Failure(TalosFailure.Server("INTERNAL", "boom"))
        val health = report(machines = allReady() + (cps[0].node to Outcome.Success(warning)) + (worker.node to failed))
        assertEquals(listOf(HealthState.FAILED, HealthState.WARNING), health.findings.map { it.state })
    }
}
