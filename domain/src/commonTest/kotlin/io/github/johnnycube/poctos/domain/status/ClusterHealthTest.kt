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
import kotlin.test.assertFalse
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
        assertEquals(5, health.findings.size)
        assertTrue(health.findings.all { it.state == HealthState.UNKNOWN })
        assertEquals(1, health.findings.count { it is HealthFinding.EtcdMembersNotAsked })
        // No voting member answered, so the quorum cannot be judged.
        assertEquals(HealthFinding.EtcdQuorumUnknown(notAnswered = 3, controlPlanes = 3), health.findings.last())
    }

    /**
     * The phone reaches one control plane node of three, whose member follows a leader. With CheckQuorum a leader
     * without a quorum steps down within an election timeout, so the quorum stands: the phone is the one cut off.
     */
    @Test
    fun aPhoneCutOffFromTwoOfThreeSeesTheQuorumThroughTheThird() {
        val down = Outcome.Failure(TalosFailure.Timeout)
        val machines = allReady() + (cps[1].node to down) + (cps[2].node to down)
        val etcd = etcdHealthy() + (cps[1].node to down) + (cps[2].node to down)
        for (lasting in listOf(false, true)) {
            val health = ClusterHealth.of(members, machines, etcd, cps[0] to Outcome.Success(etcdMembers), noLeaderLasting = lasting)
            assertTrue(health.findings.none { it is HealthFinding.EtcdQuorumLost || it is HealthFinding.EtcdQuorumUnknown })
            assertEquals(2, health.findings.count { it is HealthFinding.MachineUnreachable })
            assertEquals(HealthState.UNKNOWN, health.state)
        }
    }

    /** Only a learner answers. It never campaigns, so the leader it names may be long gone: not judged. */
    @Test
    fun onlyALearnerReachableCannotJudgeTheQuorum() {
        val down = Outcome.Failure(TalosFailure.Unreachable("no route to host"))
        val learner = Fixtures.etcdStatus(1UL, 2UL).copy(isLearner = true)
        val etcd = mapOf(cps[0].node to Outcome.Success(learner), cps[1].node to down, cps[2].node to down)
        val machines = allReady() + (cps[1].node to down) + (cps[2].node to down)
        for (lasting in listOf(false, true)) {
            val health = ClusterHealth.of(members, machines, etcd, cps[0] to Outcome.Success(etcdMembers), noLeaderLasting = lasting)
            assertTrue(HealthFinding.EtcdQuorumUnknown(notAnswered = 2, controlPlanes = 3) in health.findings)
            assertTrue(health.findings.none { it is HealthFinding.EtcdQuorumLost })
        }
    }

    /** The phone reaches no control plane node at all. */
    @Test
    fun noControlPlaneNodeReachableCannotJudgeTheQuorum() {
        val down = Outcome.Failure(TalosFailure.Unreachable("no route to host"))
        val health = report(
            machines = members.associate { it.node to down },
            etcd = cps.associate { it.node to down },
            list =
            cps[0] to down,
        )
        assertTrue(HealthFinding.EtcdQuorumUnknown(notAnswered = 3, controlPlanes = 3) in health.findings)
        assertEquals(HealthState.UNKNOWN, health.state)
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

    /** Without a control plane node etcd cannot be judged, so the cluster is not called healthy. */
    @Test
    fun aClusterWithoutControlPlaneNodesAsksNoEtcdAndIsNotHealthy() {
        val workers = listOf(worker)
        val health = ClusterHealth.of(workers, mapOf(worker.node to ready), emptyMap(), null)
        assertEquals(listOf<HealthFinding>(HealthFinding.NoControlPlane), health.findings)
        assertEquals(HealthState.UNKNOWN, health.state)
        assertEquals(0, health.asking)
        assertEquals(null, health.etcdVoting)
    }

    /** No members, nothing to judge and nothing invented. */
    @Test
    fun noMembersHaveNoFindings() {
        val health = ClusterHealth.of(emptyList(), emptyMap(), emptyMap(), null)
        assertEquals(emptyList(), health.findings)
        assertEquals(0, health.machines)
    }

    /** etcd lists a voting member that discovery does not show; its missing vote is a warning. */
    @Test
    fun anEtcdMemberDiscoveryDoesNotShowIsAFinding() {
        val two = cps.take(2)
        val list = (1..3).map { Fixtures.etcdMember(it.toULong(), "cp-$it", "10.0.0.$it") }
        val health = ClusterHealth.of(
            two,
            two.associate { it.node to ready },
            two.mapIndexed { index, cp -> cp.node to Outcome.Success(Fixtures.etcdStatus((index + 1).toULong(), 1UL)) }.toMap(),
            two[0] to Outcome.Success(list),
        )
        assertEquals(listOf<HealthFinding>(HealthFinding.EtcdMemberNotSeen("cp-3")), health.findings)
        assertEquals(HealthState.WARNING, health.state)
        assertEquals(2 to 3, health.etcdHealthy to health.etcdVoting)
    }

    /** Fewer healthy members than voting ones is never healthy, even without a finding that explains it. */
    @Test
    fun fewerHealthyThanVotingIsNeverHealthy() {
        val report = ClusterHealthReport(emptyList(), asking = 0, ready = 3, machines = 3, etcdHealthy = 2, etcdVoting = 3)
        assertEquals(HealthState.WARNING, report.state)
    }

    /**
     * The first control plane node is out of reach. Its etcd status and the member list it could not give
     * are folded into its one finding; the member list then comes from the next node that answers (the member list).
     */
    @Test
    fun aMemberListThatCouldNotBeAskedOfANodeOutOfReachIsNotSaidTwice() {
        val down = Outcome.Failure(TalosFailure.Unreachable("no route"))
        val health = report(
            machines = allReady() + (cps[0].node to down),
            etcd = etcdHealthy() + (cps[0].node to down),
            list = cps[0] to down,
        )
        assertEquals(listOf<HealthFinding>(HealthFinding.MachineUnreachable("cp-1", down.failure)), health.findings)
        assertEquals(HealthState.UNKNOWN, health.state)
    }

    @Test
    fun aMemberListFromTheNextNodeCountsTheQuorum() {
        val down = Outcome.Failure(TalosFailure.Unreachable("no route"))
        val health = report(
            machines = allReady() + (cps[0].node to down),
            etcd = etcdHealthy() + (cps[0].node to down),
            list = cps[1] to Outcome.Success(etcdMembers),
        )
        assertEquals(listOf<HealthFinding>(HealthFinding.MachineUnreachable("cp-1", down.failure)), health.findings)
        assertEquals(2 to 3, health.etcdHealthy to health.etcdVoting)
    }

    /**
     * A real outage of two of three. cp-2 and cp-3 answer, their etcd does not, and cp-1 knows no
     * leader. For less than [NoLeaderWatch.Lasts] that may be an election: no alarm. Once it lasts, the quorum is lost.
     */
    @Test
    fun etcdDownOnTwoNodesLosesTheQuorumOnceNoLeaderLasts() {
        val down = Outcome.Failure(TalosFailure.Unreachable("etcd: connection refused"))
        val etcd = mapOf(cps[0].node to Outcome.Success(Fixtures.etcdNoLeader(1UL)), cps[1].node to down, cps[2].node to down)
        val brief = report(etcd = etcd)
        assertTrue(brief.findings.none { it is HealthFinding.EtcdQuorumLost || it is HealthFinding.EtcdQuorumUnknown })
        assertTrue(HealthFinding.EtcdNoLeader("cp-1") in brief.findings)
        assertEquals(2, brief.findings.count { it is HealthFinding.EtcdNotAsked })
        assertTrue(ClusterHealth.noMemberHasALeader(cps, etcd))
        val health = ClusterHealth.of(members, allReady(), etcd, cps[0] to Outcome.Success(etcdMembers), noLeaderLasting = true)
        assertEquals(HealthFinding.EtcdQuorumLost(answered = 1, notAnswered = 2), health.findings.first())
        assertTrue(HealthFinding.EtcdNoLeader("cp-1", lasting = true) in health.findings)
        assertEquals(HealthState.FAILED, health.state)
    }

    /**
     * No member has a leader in one answer, each with the error a real etcd adds then. An ordinary
     * election looks so: unknown, not a lost quorum, and not a failure.
     */
    @Test
    fun membersWithoutALeaderAreUnknownNotLost() {
        val etcd = cps.mapIndexed { index, cp -> cp.node to Outcome.Success(Fixtures.etcdNoLeader((index + 1).toULong())) }.toMap()
        val health = report(etcd = etcd)
        assertEquals(cps.map { HealthFinding.EtcdNoLeader(it.hostname) }, health.findings)
        assertTrue(health.findings.none { it is HealthFinding.EtcdQuorumLost })
        assertEquals(0 to 3, health.etcdHealthy to health.etcdVoting)
        assertEquals(HealthState.UNKNOWN, health.state)
    }

    /** One member in an election and two healthy: the quorum stands, and nothing is called healthy before it ends. */
    @Test
    fun oneMemberInAnElectionIsUnknown() {
        val health = report(etcd = etcdHealthy() + (cps[2].node to Outcome.Success(Fixtures.etcdNoLeader(3UL))))
        assertEquals(listOf<HealthFinding>(HealthFinding.EtcdNoLeader("cp-3")), health.findings)
        assertEquals(HealthState.UNKNOWN, health.state)
    }

    /** No leader anywhere for longer than an election is a warning on each member, and a lost quorum. */
    @Test
    fun noLeaderThatLastsLosesTheQuorum() {
        val etcd = cps.mapIndexed { index, cp -> cp.node to Outcome.Success(Fixtures.etcdNoLeader((index + 1).toULong())) }.toMap()
        assertTrue(ClusterHealth.noMemberHasALeader(cps, etcd))
        val health = ClusterHealth.of(members, allReady(), etcd, cps[0] to Outcome.Success(etcdMembers), noLeaderLasting = true)
        assertEquals(
            listOf<HealthFinding>(HealthFinding.EtcdQuorumLost(answered = 3)) +
                cps.map { HealthFinding.EtcdNoLeader(it.hostname, lasting = true) },
            health.findings,
        )
        assertEquals(HealthState.FAILED, health.state)
    }

    /** One member with a leader, or one that did not answer, is not "no leader anywhere". */
    @Test
    fun aLeaderAnywhereOrAMissingAnswerIsNotNoLeaderAnywhere() {
        val noLeader = cps.mapIndexed { index, cp -> cp.node to Outcome.Success(Fixtures.etcdNoLeader((index + 1).toULong())) }.toMap()
        assertFalse(ClusterHealth.noMemberHasALeader(cps, noLeader + (cps[1].node to Outcome.Success(Fixtures.etcdStatus(2UL, 1UL)))))
        assertFalse(ClusterHealth.noMemberHasALeader(cps, noLeader - cps[1].node))
        assertFalse(ClusterHealth.noMemberHasALeader(emptyList(), noLeader))
        val health = ClusterHealth.of(
            members,
            allReady(),
            noLeader + (cps[1].node to Outcome.Success(Fixtures.etcdStatus(2UL, 1UL))),
            cps[0] to Outcome.Success(etcdMembers),
            noLeaderLasting = true,
        )
        assertEquals(listOf<HealthFinding>(HealthFinding.EtcdNoLeader("cp-1"), HealthFinding.EtcdNoLeader("cp-3")), health.findings)
        assertEquals(HealthState.UNKNOWN, health.state)
    }

    /** The "no leader" error with an alarm beside it is the alarm's: not healthy, not an election. */
    @Test
    fun anAlarmBesideNoLeaderIsNotAnElection() {
        val alarm = Fixtures.etcdStatus(3UL, 0UL, listOf(EtcdMemberStatus.NO_LEADER_ERROR, "NOSPACE"))
        val health = report(etcd = etcdHealthy() + (cps[2].node to Outcome.Success(alarm)))
        assertEquals(listOf<HealthFinding>(HealthFinding.EtcdNotHealthy("cp-3", TalosHealth.of(alarm))), health.findings)
        assertEquals("NOSPACE", TalosHealth.of(alarm).reason)
    }

    /**
     * etcd's alarms are the cluster's, and every member lists them. With a leader each member keeps its vote:
     * the alarm is a finding on each, not a lost quorum.
     */
    @Test
    fun anAlarmOnEveryMemberWithALeaderHoldsTheQuorum() {
        val etcd = cps.mapIndexed { index, cp ->
            cp.node to Outcome.Success(Fixtures.etcdStatus((index + 1).toULong(), 1UL, listOf("NOSPACE")))
        }
        val health = report(etcd = etcd.toMap())
        assertTrue(health.findings.none { it is HealthFinding.EtcdQuorumLost })
        assertEquals(cps.map { it.hostname }, health.findings.filterIsInstance<HealthFinding.EtcdNotHealthy>().map { it.hostname })
        assertEquals(HealthState.WARNING, health.state)
    }

    /** The same alarm during an election: each member is a "maybe", as without the alarm, not a lost vote. */
    @Test
    fun anAlarmDuringAnElectionIsNoLostQuorum() {
        val errors = listOf(EtcdMemberStatus.NO_LEADER_ERROR, "NOSPACE")
        val etcd = cps.mapIndexed { index, cp ->
            cp.node to Outcome.Success(Fixtures.etcdStatus((index + 1).toULong(), 0UL, errors))
        }.toMap()
        val health = report(etcd = etcd)
        assertTrue(health.findings.none { it is HealthFinding.EtcdQuorumLost })
        assertEquals(3, health.findings.count { it is HealthFinding.EtcdNotHealthy })
        assertTrue(ClusterHealth.noMemberHasALeader(cps, etcd))
    }

    /**
     * Talos names an etcd member by the short hostname, discovery shows the full one, and a renamed machine's
     * etcd keeps the old name until it restarts. A machine out of reach is paired with its member by the IP in the
     * member's URLs, so its missing vote is said once, as the machine's, not again as a member discovery does not show.
     */
    @Test
    fun aMachineIsPairedWithItsMemberByAddressNotByName() {
        val fqdn = listOf(
            Fixtures.member("cp-1.lab.example", "10.0.0.1", MachineType.CONTROL_PLANE),
            Fixtures.member("cp-2.lab.example", "10.0.0.2", MachineType.CONTROL_PLANE),
            Fixtures.member("renamed.lab.example", "10.0.0.3", MachineType.CONTROL_PLANE),
        )
        val list = (1..3).map { Fixtures.etcdMember(it.toULong(), "cp-$it", "10.0.0.$it") }
        val down = Outcome.Failure(TalosFailure.Unreachable("connection refused"))
        val health = ClusterHealth.of(
            fqdn,
            fqdn.associate { it.node to ready } + (fqdn[2].node to down),
            mapOf(
                fqdn[0].node to Outcome.Success(Fixtures.etcdStatus(1UL, 1UL)),
                fqdn[1].node to Outcome.Success(Fixtures.etcdStatus(2UL, 1UL)),
                fqdn[2].node to down,
            ),
            fqdn[0] to Outcome.Success(list),
        )
        assertEquals(listOf<HealthFinding>(HealthFinding.MachineUnreachable("renamed.lab.example", down.failure)), health.findings)
        assertEquals(2 to 3, health.etcdHealthy to health.etcdVoting)
    }

    /**
     * One member without a leader has an alarm, two have none. The alarm does not give it a leader, so
     * once no leader lasts, the quorum is lost.
     */
    @Test
    fun anAlarmDoesNotKeepNoLeaderFromLasting() {
        val etcd = mapOf(
            cps[0].node to Outcome.Success(Fixtures.etcdStatus(1UL, 0UL, listOf(EtcdMemberStatus.NO_LEADER_ERROR, "NOSPACE"))),
            cps[1].node to Outcome.Success(Fixtures.etcdNoLeader(2UL)),
            cps[2].node to Outcome.Success(Fixtures.etcdNoLeader(3UL)),
        )
        assertTrue(ClusterHealth.noMemberHasALeader(cps, etcd))
        val health = ClusterHealth.of(members, allReady(), etcd, cps[0] to Outcome.Success(etcdMembers), noLeaderLasting = true)
        assertEquals(HealthFinding.EtcdQuorumLost(answered = 3), health.findings.first())
        assertEquals(2, health.findings.count { it is HealthFinding.EtcdNoLeader && it.lasting })
        assertEquals(HealthState.FAILED, health.state)
    }

    /** A node that did not answer has no say: the others decide, if one of them answered. */
    @Test
    fun aMemberThatDidNotAnswerHasNoSayOnTheLeader() {
        val down = Outcome.Failure(TalosFailure.Unreachable("connection refused"))
        val noLeader = cps.mapIndexed { index, cp -> cp.node to Outcome.Success(Fixtures.etcdNoLeader((index + 1).toULong())) }.toMap()
        assertTrue(ClusterHealth.noMemberHasALeader(cps, noLeader + (cps[2].node to down)))
        assertFalse(ClusterHealth.noMemberHasALeader(cps, etcdHealthy() + (cps[2].node to down)))
        assertFalse(ClusterHealth.noMemberHasALeader(cps, cps.associate { it.node to down }))
    }

    /** One control plane out of reach and two without a leader for long: the quorum is lost. */
    @Test
    fun oneOutOfReachAndTwoWithoutALeaderForLongLoseTheQuorum() {
        val down = Outcome.Failure(TalosFailure.Unreachable("connection refused"))
        val etcd = mapOf(
            cps[0].node to Outcome.Success(Fixtures.etcdNoLeader(1UL)),
            cps[1].node to Outcome.Success(Fixtures.etcdNoLeader(2UL)),
            cps[2].node to down,
        )
        val machines = allReady() + (cps[2].node to down)
        val members = cps[0] to Outcome.Success(etcdMembers)
        val election = ClusterHealth.of(this.members, machines, etcd, members)
        assertTrue(election.findings.none { it is HealthFinding.EtcdQuorumLost })
        val lasting = ClusterHealth.of(this.members, machines, etcd, members, noLeaderLasting = true)
        assertEquals(HealthFinding.EtcdQuorumLost(answered = 2, notAnswered = 1), lasting.findings.first())
        assertEquals(2, lasting.findings.count { it is HealthFinding.EtcdNoLeader && it.lasting })
        assertEquals(HealthState.FAILED, lasting.state)
    }

    /** One out of reach and two with a leader: no election to speak of, and two of three hold the quorum. */
    @Test
    fun oneOutOfReachAndTwoWithALeaderHoldTheQuorum() {
        val down = Outcome.Failure(TalosFailure.Unreachable("connection refused"))
        val etcd = etcdHealthy() + (cps[2].node to down)
        assertFalse(ClusterHealth.noMemberHasALeader(cps, etcd))
        val machines = allReady() + (cps[2].node to down)
        val health = ClusterHealth.of(members, machines, etcd, cps[0] to Outcome.Success(etcdMembers), noLeaderLasting = true)
        assertTrue(health.findings.none { it is HealthFinding.EtcdQuorumLost || it is HealthFinding.EtcdNoLeader })
        assertEquals(2 to 3, health.etcdHealthy to health.etcdVoting)
    }

    /** A machine out of reach at one endpoint, whose other endpoint lacks its name, is out of reach. */
    @Test
    fun aMachineOutOfReachBesideAnEndpointWithoutItsNameIsUnknownNotFailed() {
        val down = Outcome.Failure(TalosFailure.ServerNameMismatch("talos.lan", listOf("10.0.0.3"), everyEndpoint = false))
        val health = report(machines = allReady() + (cps[2].node to down), etcd = etcdHealthy() + (cps[2].node to down))
        assertEquals(listOf<HealthFinding>(HealthFinding.MachineUnreachable("cp-3", down.failure)), health.findings)
        assertEquals(HealthState.UNKNOWN, health.state)
        assertEquals(2 to 3, health.etcdHealthy to health.etcdVoting)
    }

    /** A missing name on every endpoint is a setup to fix: the machine could not be asked, and that is a failure. */
    @Test
    fun aMachineWhoseEveryEndpointLacksItsNameIsAFailure() {
        val refused = Outcome.Failure(TalosFailure.ServerNameMismatch("talos.lan", listOf("10.0.0.21"), everyEndpoint = true))
        val health = report(machines = allReady() + (worker.node to refused))
        assertEquals(listOf<HealthFinding>(HealthFinding.MachineNotAsked("worker-1", refused.failure)), health.findings)
        assertEquals(HealthState.FAILED, health.state)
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

    /** Said once, as unknown: the machine was never asked, for its etcd neither. */
    @Test
    fun aMachineWithoutANameIsOneUnknownFinding() {
        val nameless = cps[2].copy(hostname = "", addresses = emptyList())
        val failure = Outcome.Failure(TalosFailure.UnaskableNode)
        val health = ClusterHealth.of(
            cps.take(2) + nameless,
            mapOf(cps[0].node to ready, cps[1].node to ready, nameless.node to failure),
            etcdHealthy() - cps[2].node + (nameless.node to failure),
            cps[0] to Outcome.Success(etcdMembers.take(2)),
        )
        assertEquals(listOf<HealthFinding>(HealthFinding.MachineNotAsked("", TalosFailure.UnaskableNode)), health.findings)
        assertEquals(HealthState.UNKNOWN, health.state)
    }
}
