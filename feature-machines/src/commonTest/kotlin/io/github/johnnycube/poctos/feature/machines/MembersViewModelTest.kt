package io.github.johnnycube.poctos.feature.machines

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.CertificateKind
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.KubernetesApi
import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.ListSort
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.Pock8sState
import io.github.johnnycube.poctos.domain.model.SortedList
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthFinding
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.domain.status.VersionShare
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMembers
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class MembersViewModelTest {
    private val harness = Harness()
    private val cluster = DemoTalos.homelab.id
    private val membersRoute = Route.Members(cluster)
    private val navigator = RecordingNavigator(DrillStack(Route.Home).push(membersRoute))

    private fun TestScope.viewModel(
        id: ClusterId = cluster,
        savedState: SavedStateHandle = SavedStateHandle(),
    ) = MembersViewModel(
        id,
        harness.useCases,
        navigator,
        savedState,
        CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        testScheduler.timeSource,
        age,
    )

    /** The clock of the answers' age. */
    private val age = TestTimeSource()

    private fun MembersViewModel.age() = state.value.answeredAt?.elapsedNow()

    private fun MembersState.hostnames() = rows.map { it.member.hostname }

    @Test
    fun everyMachineIsListedControlPlaneFirstWithItsOwnStatus() = runTest {
        val state = viewModel().state.value
        assertFalse(state.loading)
        assertEquals(
            listOf("talos-cp-1", "talos-cp-2", "talos-cp-3", "talos-worker-1", "talos-worker-2"),
            state.rows.map { it.member.hostname },
        )
        val worker2 = state.rows.last().status
        assertIs<NodeStatus.Known>(worker2)
        assertEquals(HealthState.WARNING, worker2.verdict.state)
        assertTrue(state.rows.dropLast(1).all { (it.status as NodeStatus.Known).verdict.state == HealthState.HEALTHY })
        assertEquals(5, harness.homelab.calls.count { it.first == TalosCall.MACHINE_STATUS })
    }

    @Test
    fun aNodeThatDoesNotAnswerFailsOnlyItsOwnRow() = runTest {
        val machine = harness.homelab.machines.getValue("10.20.0.22")
        harness.homelab.machines["10.20.0.22"] =
            machine.copy(failures = mapOf(TalosCall.MACHINE_STATUS to TalosFailure.Unreachable("no route to host")))
        val state = viewModel().state.value
        assertNull(state.failure)
        assertEquals(TalosFailure.Unreachable("no route to host"), (state.rows.last().status as NodeStatus.Failed).failure)
        assertEquals(4, state.rows.count { it.status is NodeStatus.Known })
    }

    @Test
    fun aFailedMemberListIsShownNotHidden() = runTest {
        val state = viewModel(DemoTalos.offline.id).state.value
        assertFalse(state.loading)
        assertEquals(TalosFailure.Unreachable("connection refused"), state.failure)
        assertTrue(state.rows.isEmpty())
    }

    @Test
    fun aFailedRefreshKeepsTheListAndShowsTheFailureAbove() = runTest {
        val members = viewModel()
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Timeout
        members.onIntent(MembersIntent.Refresh)
        val state = members.state.value
        assertEquals(TalosFailure.NoNodeAnswered(listOf("10.20.0.11"), TalosFailure.Timeout), state.failure)
        assertEquals(5, state.rows.size)
        assertFalse(state.refreshing)
    }

    /** The list answers again before the machines do: until each has, its row and the health say that they do not know. */
    @Test
    fun aRowStaysOldUntilItsMachineAnswersAgain() = runTest {
        val members = viewModel()
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Timeout
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.rows.all { members.state.value.isOutdated(it) })
        harness.homelab.failures.clear()
        harness.homelab.hold(TalosCall.MACHINE_STATUS, nodes = setOf("10.20.0.13"))
        members.onIntent(MembersIntent.Refresh)
        val asking = members.state.value
        assertNull(asking.failure)
        assertEquals(listOf("talos-cp-3"), asking.rows.filter(asking::isOutdated).map { it.member.hostname })
        assertEquals(1, asking.health?.asking)
        harness.homelab.release()
        assertTrue(members.state.value.rows.none { members.state.value.isOutdated(it) })
    }

    /** Eight hours locked, then the list answers and one machine does not yet: its "Ready" is eight hours old, and so is the age. */
    @Test
    fun theAnswersAreAsOldAsTheOldestStatusShown() = runTest {
        val members = viewModel()
        assertEquals(Duration.ZERO, members.age())
        age += 8.hours
        harness.homelab.hold(TalosCall.MACHINE_STATUS, nodes = setOf("10.20.0.13"))
        members.onIntent(MembersIntent.Refresh)
        assertIs<NodeStatus.Known>(members.state.value.rows.single { it.member.node == "10.20.0.13" }.status)
        assertEquals(8.hours, members.age())
        // Counted from the list: the other machines answered right after it, not when the last one did.
        age += 10.seconds
        harness.homelab.release()
        assertEquals(10.seconds, members.age())
    }

    /** The cluster's health is judged on etcd's answers too. */
    @Test
    fun theAnswersAreAsOldAsEtcdsToo() = runTest {
        val members = viewModel()
        age += 8.hours
        harness.homelab.hold(TalosCall.ETCD_STATUS, nodes = setOf("10.20.0.13"))
        members.onIntent(MembersIntent.Refresh)
        assertEquals(8.hours, members.age())
        harness.homelab.release()
        assertEquals(Duration.ZERO, members.age())
    }

    /** A machine that failed has answered for now: the failure stands on its row. */
    @Test
    fun aMachineThatFailsDoesNotKeepTheOldAge() = runTest {
        val members = viewModel()
        age += 8.hours
        val machine = harness.homelab.machines.getValue("10.20.0.22")
        harness.homelab.machines["10.20.0.22"] = machine.copy(failures = mapOf(TalosCall.MACHINE_STATUS to TalosFailure.Timeout))
        members.onIntent(MembersIntent.Refresh)
        assertEquals(Duration.ZERO, members.age())
    }

    /** Cut off by the lock or by the next refresh, some rows are still from before. */
    @Test
    fun aRefreshThatWasCancelledKeepsTheOldAge() = runTest {
        val members = viewModel()
        age += 8.hours
        harness.homelab.hold(TalosCall.MACHINE_STATUS, nodes = setOf("10.20.0.13"))
        members.onIntent(MembersIntent.Refresh)
        age += 1.hours
        members.onIntent(MembersIntent.Refresh)
        assertEquals(9.hours, members.age())
        harness.sessions.disposeAll()
        assertEquals(9.hours, members.age())
    }

    @Test
    fun aFailedRefreshOfTheListKeepsTheAge() = runTest {
        val members = viewModel()
        age += 8.hours
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Timeout
        members.onIntent(MembersIntent.Refresh)
        assertEquals(8.hours, members.age())
    }

    /** The first visit, cut off by the lock: what did answer has an age all the same. */
    @Test
    fun aFirstLoadThatWasCancelledHasAnAge() = runTest {
        harness.homelab.hold(TalosCall.MACHINE_STATUS, nodes = setOf("10.20.0.13"))
        val members = viewModel()
        harness.sessions.disposeAll()
        age += 8.hours
        assertEquals(4, members.state.value.rows.count { it.status is NodeStatus.Known })
        assertEquals(8.hours, members.age())
    }

    /** Else a cluster out of reach would be asked again before its list was given up. */
    @Test
    fun theListIsGivenUpBeforeTheNextRefresh() {
        assertEquals(30.seconds, AutoRefreshPeriod)
        assertTrue(LoadMembers.AT_MOST < AutoRefreshPeriod)
    }

    @Test
    fun aClusterThatNeverAnsweredHasNoAge() = runTest { assertNull(viewModel(DemoTalos.offline.id).age()) }

    @Test
    fun openingAMachineDrillsAndOpeningAnotherReplacesIt() = runTest {
        val members = viewModel()
        val rows = members.state.value.rows
        members.onIntent(MembersIntent.Open(rows[0].member))
        members.onIntent(MembersIntent.Open(rows[3].member))
        assertEquals(
            listOf(
                "drill ${Route.Machine(cluster, "10.20.0.11", "talos-cp-1", controlPlane = true)}",
                "replace ${Route.Machine(cluster, "10.20.0.21", "talos-worker-1", controlPlane = false)}",
            ),
            navigator.moves,
        )
        assertEquals(
            listOf(Route.Home, membersRoute, Route.Machine(cluster, "10.20.0.21", "talos-worker-1", false)),
            navigator.stack.value.routes,
        )
        assertEquals("10.20.0.21", members.state.value.selectedNode)
    }

    @Test
    fun anUnlockOrAGrantLoadsAgain() = runTest {
        viewModel()
        val before = harness.homelab.calls.count { it.first == TalosCall.MEMBERS }
        harness.sessions.renew()
        assertEquals(before + 1, harness.homelab.calls.count { it.first == TalosCall.MEMBERS })
    }

    /** A list no longer on the stack asks nothing on an unlock; opened again, it loads what it missed. */
    @Test
    fun aClosedListDoesNotLoadOnAnUnlock() = runTest {
        viewModel()
        val before = harness.homelab.calls.count { it.first == TalosCall.MEMBERS }
        navigator.navigate(Route.Home)
        harness.sessions.renew()
        assertEquals(before, harness.homelab.calls.count { it.first == TalosCall.MEMBERS })
        navigator.navigate(membersRoute)
        assertEquals(before + 1, harness.homelab.calls.count { it.first == TalosCall.MEMBERS })
    }

    @Test
    fun aLockCancelsTheLoadAndNothingItAnswersReachesTheState() = runTest {
        val members = viewModel()
        val before = members.state.value
        val session = harness.homelab.apply { hold() }
        members.onIntent(MembersIntent.Refresh)
        assertEquals(1, session.inFlight)

        harness.sessions.disposeAll()
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.MEMBERS to "10.20.0.11"), session.cancelled)
        assertEquals(0, session.inFlightAtClose, "the call ended before its session closed")
        assertEquals(before.rows, members.state.value.rows)
        assertNull(members.state.value.failure, "the closed session's failure is not shown")
    }

    @Test
    fun aLockCancelsTheStatusesOfTheRowsToo() = runTest {
        val members = viewModel()
        val rows = members.state.value.rows
        val session = harness.homelab.apply { hold(TalosCall.MACHINE_STATUS) }
        members.onIntent(MembersIntent.Refresh)
        assertEquals(5, session.inFlight)

        harness.sessions.disposeAll()
        assertEquals(5, session.cancelled.size)
        assertEquals(0, session.inFlightAtClose)
        assertEquals(rows, members.state.value.rows, "every row keeps its last status")
    }

    @Test
    fun afterTheUnlockNoFailureFlashesAndTheListLoadsAgain() = runTest {
        val members = viewModel()
        val seen = mutableListOf<MembersState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { members.state.collect { seen += it } }
        // A gateway that cannot stop the call: it fails with the closed session's failure after the lock.
        harness.homelab.apply {
            hold()
            ignoresCancellation = true
        }
        members.onIntent(MembersIntent.Refresh)
        harness.sessions.disposeAll()
        harness.sessions.resume()

        val after = members.state.value
        assertTrue(seen.none { it.failure != null || it.rows.any { row -> row.status is NodeStatus.Failed } }, "seen: $seen")
        assertEquals(5, after.rows.size)
        assertFalse(after.refreshing)
        assertEquals(1, harness.homelab.calls.count { it.first == TalosCall.MEMBERS }, "the new session was asked again")
    }

    @Test
    fun whileLockedARefreshAsksNothing() = runTest {
        val members = viewModel()
        harness.sessions.disposeAll()
        val before = members.state.value
        members.onIntent(MembersIntent.Refresh)
        assertEquals(before, members.state.value)
        assertTrue(harness.homelab.calls.isEmpty())
    }

    @Test
    fun resolvingAsksForLocalNetworkAccessAndLoadsAgain() = runTest {
        harness.network.permission = LocalNetworkPermission.NOT_ASKED
        val members = viewModel()
        val before = harness.homelab.calls.count { it.first == TalosCall.MEMBERS }
        members.onIntent(MembersIntent.Resolve)
        assertEquals(1, harness.network.requests)
        assertEquals(before + 1, harness.homelab.calls.count { it.first == TalosCall.MEMBERS })
    }

    @Test
    fun theHealthNamesTheMachineThatIsNotReadyAndCountsEtcd() = runTest {
        val health = assertNotNull(viewModel().state.value.health)
        assertEquals(HealthState.WARNING, health.state)
        assertEquals(4, health.ready)
        assertEquals(5, health.machines)
        assertEquals(3, health.etcdHealthy)
        assertEquals(3, health.etcdVoting)
        val finding = assertIs<HealthFinding.MachineNotReady>(health.findings.single())
        assertEquals("talos-worker-2", finding.hostname)
    }

    /** The rows of a failed refresh are the last answer, so no verdict is drawn from them. */
    @Test
    fun aFailedRefreshShowsNoHealth() = runTest {
        val members = viewModel()
        assertNotNull(members.state.value.health)
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Unreachable("no route to host")
        members.onIntent(MembersIntent.Refresh)
        assertEquals(5, members.state.value.rows.size)
        assertNull(members.state.value.health)

        harness.homelab.failures.clear()
        members.onIntent(MembersIntent.Refresh)
        assertNotNull(members.state.value.health)
    }

    /** The first control plane node cannot list the members; the next one does, and etcd is counted. */
    @Test
    fun theMemberListComesFromTheFirstControlPlaneThatAnswersIt() = runTest {
        val machine = harness.homelab.machines.getValue("10.20.0.11")
        harness.homelab.machines["10.20.0.11"] =
            machine.copy(failures = mapOf(TalosCall.ETCD_MEMBERS to TalosFailure.Unreachable("no route")))
        val health = assertNotNull(viewModel().state.value.health)
        assertEquals(
            listOf<String?>("10.20.0.11", "10.20.0.12"),
            harness.homelab.calls.filter { it.first == TalosCall.ETCD_MEMBERS }.map { it.second },
        )
        assertEquals(3 to 3, health.etcdHealthy to health.etcdVoting)
        assertTrue(health.findings.none { it is HealthFinding.EtcdMembersNotAsked })
    }

    /** The first control plane node is down; it is one finding, and etcd is counted from the next. */
    @Test
    fun theFirstControlPlaneDownIsOneFindingAndEtcdIsStillCounted() = runTest {
        val machine = harness.homelab.machines.getValue("10.20.0.11")
        val down = TalosFailure.Unreachable("no route to host")
        // Discovery answers through the endpoint; every call to the node itself fails.
        harness.homelab.machines["10.20.0.11"] = machine.copy(failures = (TalosCall.entries - TalosCall.MEMBERS).associateWith { down })
        val health = assertNotNull(viewModel().state.value.health)
        assertEquals(
            listOf("talos-cp-1", "talos-worker-2"),
            health.findings.map {
                when (it) {
                    is HealthFinding.MachineUnreachable -> it.hostname
                    is HealthFinding.MachineNotReady -> it.hostname
                    else -> error("unexpected $it")
                }
            }.sorted(),
        )
        assertEquals(2 to 3, health.etcdHealthy to health.etcdVoting)
    }

    private val controlPlanes = listOf("10.20.0.11", "10.20.0.12", "10.20.0.13")

    /** Leader [of] on [nodes]; without one, with the error a real etcd then reports. */
    private fun leader(of: ULong, nodes: List<String> = controlPlanes) = nodes.forEach { node ->
        val machine = harness.homelab.machines.getValue(node)
        val errors = if (of == 0UL) listOf(EtcdMemberStatus.NO_LEADER_ERROR) else emptyList()
        harness.homelab.machines[node] = machine.copy(etcdStatus = machine.etcdStatus!!.copy(leaderId = of, errors = errors))
    }

    private fun MembersViewModel.noLeader() = assertNotNull(state.value.health).findings.filterIsInstance<HealthFinding.EtcdNoLeader>()

    private fun MembersViewModel.quorumLost() = assertNotNull(state.value.health).findings.any { it is HealthFinding.EtcdQuorumLost }

    /**
     * One poll during an election, as a real etcd answers it, each member with its "no leader" error. That
     * error is the missing leader, not an alarm: unknown, not a failure, and the quorum is not lost.
     */
    @Test
    fun anElectionAsARealEtcdReportsItIsUnknown() = runTest {
        leader(0UL)
        val members = viewModel()
        val health = assertNotNull(members.state.value.health)
        assertEquals(3, members.noLeader().count { it.state == HealthState.UNKNOWN })
        assertTrue(health.findings.none { it is HealthFinding.EtcdNotHealthy || it is HealthFinding.EtcdQuorumLost })
        // The demo's worker-2 is not ready: a warning, not a failure.
        assertEquals(HealthState.WARNING, health.state)
    }

    /**
     * A poll during an ordinary leader election finds no member with a leader: unknown, never a lost quorum. Two polls
     * close together, as a refresh by hand or a reopened list makes, are still one election.
     */
    @Test
    fun twoQuickPollsWithoutALeaderAreAnElection() = runTest {
        leader(0UL)
        val members = viewModel()
        assertEquals(3, members.noLeader().count { it.state == HealthState.UNKNOWN })
        assertFalse(members.quorumLost())

        testScheduler.advanceTimeBy(9.seconds)
        members.onIntent(MembersIntent.Refresh)
        assertEquals(3, members.noLeader().count { !it.lasting })
        assertFalse(members.quorumLost())
    }

    /**
     * No member gets a leader, poll after poll (the peers cannot reach each other). Once that lasts 10 s
     * across fresh answers it is no election: a warning on each member, and the quorum is lost. A leader ends it.
     */
    @Test
    fun noLeaderForTenSecondsLosesTheQuorum() = runTest {
        leader(0UL)
        val members = viewModel()
        repeat(3) {
            testScheduler.advanceTimeBy(4.seconds)
            members.onIntent(MembersIntent.Refresh)
        }
        assertEquals(3, members.noLeader().count { it.lasting && it.state == HealthState.WARNING })
        assertTrue(members.quorumLost())
        // The demo's worker-2 is not ready, a warning; the lost quorum is worse.
        assertEquals(HealthState.FAILED, assertNotNull(members.state.value.health).state)

        leader(1UL)
        members.onIntent(MembersIntent.Refresh)
        assertEquals(emptyList(), members.noLeader())
        assertFalse(members.quorumLost())
    }

    /**
     * A poll counts only once every control plane answered in it. 11 s after a poll without a leader, one
     * node answers without a leader again while the others, which have one now, are still asked: with the answers of
     * the poll before that would be "no leader anywhere", and it is not.
     */
    @Test
    fun aPollCountsOnlyOnceEveryControlPlaneAnsweredInIt() = runTest {
        leader(0UL)
        val members = viewModel()
        testScheduler.advanceTimeBy(11.seconds)
        leader(1UL, nodes = controlPlanes.drop(1))
        harness.homelab.hold(TalosCall.ETCD_STATUS, nodes = controlPlanes.drop(1).toSet())
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.noLeader().none { it.lasting })
        assertFalse(members.quorumLost())
        harness.homelab.release()
        assertEquals(listOf("talos-cp-1"), members.noLeader().map { it.hostname })
        assertFalse(members.quorumLost())
    }

    /**
     * cp-1 has no leader and an alarm, the others no leader, poll after poll for a minute. The alarm does not
     * keep it from lasting: each member without one is a lasting warning, and the quorum is lost.
     */
    @Test
    fun anAlarmBesideNoLeaderStillLetsItLast() = runTest {
        leader(0UL)
        val cp1 = harness.homelab.machines.getValue(controlPlanes[0])
        val alarmed = cp1.etcdStatus!!.copy(errors = listOf(EtcdMemberStatus.NO_LEADER_ERROR, "NOSPACE"))
        harness.homelab.machines[controlPlanes[0]] = cp1.copy(etcdStatus = alarmed)
        val members = viewModel()
        repeat(2) {
            testScheduler.advanceTimeBy(30.seconds)
            members.onIntent(MembersIntent.Refresh)
        }
        assertEquals(2, members.noLeader().count { it.lasting })
        assertTrue(members.quorumLost())
        assertEquals(HealthState.FAILED, assertNotNull(members.state.value.health).state)
    }

    /**
     * cp-3 is a learner that still names an old leader, which a learner keeps since it never campaigns; the
     * two voters have no leader for a minute. The learner's leader id ends nothing: lasting, and the quorum is lost.
     */
    @Test
    fun aLearnersOutdatedLeaderDoesNotEndTheWatch() = runTest {
        leader(0UL, nodes = controlPlanes.take(2))
        val cp3 = harness.homelab.machines.getValue(controlPlanes[2])
        harness.homelab.machines[controlPlanes[2]] = cp3.copy(etcdStatus = cp3.etcdStatus!!.copy(leaderId = 1UL, isLearner = true))
        val members = viewModel()
        repeat(2) {
            testScheduler.advanceTimeBy(30.seconds)
            members.onIntent(MembersIntent.Refresh)
        }
        assertEquals(2, members.noLeader().count { it.lasting })
        assertTrue(members.quorumLost())
        assertEquals(HealthState.FAILED, assertNotNull(members.state.value.health).state)
    }

    /**
     * A control plane out of reach has no say. Two that answer without a leader for 10 s or more
     * have lost the quorum with it; two with a leader hold it.
     */
    @Test
    fun oneOutOfReachAndTwoWithoutALeaderForLongLoseTheQuorum() = runTest {
        val down = controlPlanes[2]
        val machine = harness.homelab.machines.getValue(down)
        harness.homelab.machines[down] = machine.copy(failures = mapOf(TalosCall.ETCD_STATUS to TalosFailure.Unreachable("refused")))
        leader(0UL, nodes = controlPlanes.take(2))
        val members = viewModel()
        assertFalse(members.quorumLost())
        testScheduler.advanceTimeBy(11.seconds)
        members.onIntent(MembersIntent.Refresh)
        assertEquals(2, members.noLeader().count { it.lasting })
        assertTrue(members.quorumLost())

        leader(1UL, nodes = controlPlanes.take(2))
        members.onIntent(MembersIntent.Refresh)
        assertEquals(emptyList(), members.noLeader())
        assertFalse(members.quorumLost())
    }

    /**
     * The phone reaches one control plane node of three, which follows a leader; the other two cannot be reached.
     * Poll after poll that shows the quorum, whatever is out of reach: the phone may be the one cut off.
     */
    @Test
    fun aPhoneCutOffFromTwoControlPlanesSeesTheQuorumThroughTheThird() = runTest {
        controlPlanes.drop(1).forEach { node ->
            val machine = harness.homelab.machines.getValue(node)
            harness.homelab.machines[node] =
                machine.copy(failures = mapOf(TalosCall.ETCD_STATUS to TalosFailure.Unreachable("no route to host")))
        }
        val members = viewModel()
        repeat(3) {
            testScheduler.advanceTimeBy(30.seconds)
            members.onIntent(MembersIntent.Refresh)
        }
        val health = assertNotNull(members.state.value.health)
        assertTrue(health.findings.none { it is HealthFinding.EtcdQuorumLost || it is HealthFinding.EtcdQuorumUnknown })
        assertEquals(emptyList(), members.noLeader())
    }

    /** Only a learner answers, naming a leader it may keep long after it is gone: the quorum cannot be judged. */
    @Test
    fun onlyALearnerReachableCannotJudgeTheQuorum() = runTest {
        controlPlanes.drop(1).forEach { node ->
            val machine = harness.homelab.machines.getValue(node)
            harness.homelab.machines[node] =
                machine.copy(failures = mapOf(TalosCall.ETCD_STATUS to TalosFailure.Unreachable("no route to host")))
        }
        val cp1 = harness.homelab.machines.getValue(controlPlanes[0])
        harness.homelab.machines[controlPlanes[0]] = cp1.copy(etcdStatus = cp1.etcdStatus!!.copy(isLearner = true))
        val members = viewModel()
        testScheduler.advanceTimeBy(30.seconds)
        members.onIntent(MembersIntent.Refresh)
        val health = assertNotNull(members.state.value.health)
        assertTrue(HealthFinding.EtcdQuorumUnknown(notAnswered = 2, controlPlanes = 3) in health.findings)
        assertFalse(members.quorumLost())
    }

    /**
     * The answers of the poll before stay on screen until the new ones come, and never count as a second
     * poll. Late enough, a refresh whose etcd answers are still on their way is not lasting; their fresh answers decide.
     */
    @Test
    fun answersFromThePollBeforeNeverMakeItLasting() = runTest {
        leader(0UL)
        val members = viewModel()
        testScheduler.advanceTimeBy(11.seconds)
        leader(1UL)
        harness.homelab.hold(TalosCall.ETCD_STATUS)
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.refreshing)
        assertTrue(members.noLeader().none { it.lasting })
        assertFalse(members.quorumLost())
        harness.homelab.release()
        assertEquals(emptyList(), members.noLeader())

        // Still no leader in the fresh answers 11 s after the first poll that found none: now it lasts.
        leader(0UL)
        members.onIntent(MembersIntent.Refresh)
        testScheduler.advanceTimeBy(11.seconds)
        harness.homelab.hold(TalosCall.ETCD_STATUS)
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.noLeader().none { it.lasting })
        harness.homelab.release()
        assertTrue(members.noLeader().all { it.lasting })
        assertTrue(members.quorumLost())
    }

    @Test
    fun everyControlPlaneIsAskedForItsEtcdStatusAndOneForTheMemberList() = runTest {
        viewModel()
        assertEquals(
            listOf("10.20.0.11", "10.20.0.12", "10.20.0.13"),
            harness.homelab.calls.filter { it.first == TalosCall.ETCD_STATUS }.map { it.second }.sortedBy { it },
        )
        assertEquals(listOf<String?>("10.20.0.11"), harness.homelab.calls.filter { it.first == TalosCall.ETCD_MEMBERS }.map { it.second })
    }

    /** One node out of reach is one finding; the rest of the cluster is judged as it answered. */
    @Test
    fun aControlPlaneOutOfReachIsOneFindingAndHoldsNothingBack() = runTest {
        val machine = harness.homelab.machines.getValue("10.20.0.13")
        val unreachable = TalosFailure.Unreachable("no route to host")
        harness.homelab.machines["10.20.0.13"] =
            machine.copy(failures = mapOf(TalosCall.MACHINE_STATUS to unreachable, TalosCall.ETCD_STATUS to unreachable))
        val health = assertNotNull(viewModel().state.value.health)
        assertEquals(
            listOf("talos-cp-3", "talos-worker-2"),
            health.findings.map {
                when (it) {
                    is HealthFinding.MachineUnreachable -> it.hostname
                    is HealthFinding.MachineNotReady -> it.hostname
                    else -> error("unexpected $it")
                }
            }.sorted(),
        )
        assertEquals(0, health.asking)
    }

    /** A machine that has not answered yet is counted as asked, not as a finding, and the rest is shown meanwhile. */
    @Test
    fun machinesStillAskedAreCountedAndTheHealthIsInProgress() = runTest {
        val members = viewModel()
        harness.homelab.hold(TalosCall.MACHINE_STATUS)
        harness.homelab.machines.keys.toList().forEach { node ->
            harness.homelab.machines[node] = harness.homelab.machines.getValue(node).copy(status = Fixtures.runningStatus())
        }
        members.onIntent(MembersIntent.Refresh)
        // The rows keep their last status while they are asked again, so the health stays as it was.
        assertEquals(HealthState.WARNING, members.state.value.health?.state)

        val fresh = viewModel()
        val health = assertNotNull(fresh.state.value.health)
        assertEquals(5, health.asking)
        assertEquals(HealthState.PROGRESSING, health.state)
        harness.homelab.release()
        assertEquals(HealthState.HEALTHY, fresh.state.value.health?.state)
    }

    @Test
    fun aLockCancelsTheEtcdCallsAndTheHealthKeepsItsLastAnswer() = runTest {
        val members = viewModel()
        val health = members.state.value.health
        val session = harness.homelab.apply { hold(TalosCall.ETCD_STATUS, TalosCall.ETCD_MEMBERS) }
        members.onIntent(MembersIntent.Refresh)
        assertEquals(4, session.inFlight)

        harness.sessions.disposeAll()
        assertEquals(4, session.cancelled.size)
        assertEquals(0, session.inFlightAtClose)
        assertEquals(health, members.state.value.health)
    }

    @Test
    fun aClusterOnOneVersionHasNoSkew() = runTest {
        assertTrue(viewModel().state.value.versionSkew.isEmpty())
    }

    @Test
    fun aClusterOnTwoVersionsNamesBoth() = runTest {
        val skew = viewModel(DemoTalos.garage.id).state.value.versionSkew
        assertEquals(listOf(VersionShare("v1.14.6", 1), VersionShare("v1.14.7", 1)), skew)
    }

    @Test
    fun aCertificateOrCaNearItsEndIsAWarningAndAnExpiredOneAFailure() = runTest {
        assertTrue(viewModel().state.value.certificates.isEmpty())

        val caEnd = Instant.parse("2026-12-20T00:00:00Z")
        harness.caDates.byPem = mapOf(DemoTalos.homelab.caPem to caEnd)
        assertEquals(listOf(CertificateNotice(CertificateKind.CA, caEnd, expired = false)), viewModel().state.value.certificates)

        harness.time.advanceBy(365.days)
        val notices = viewModel().state.value.certificates
        assertEquals(listOf(CertificateKind.CLIENT, CertificateKind.CA), notices.map { it.kind })
        assertTrue(notices.all { it.expired })
    }

    /** An expired certificate is often why the list failed; the notice is there all the same. */
    @Test
    fun theCertificateNoticesStayWhenTheListFails() = runTest {
        harness.time.advanceBy(365.days)
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Unauthenticated
        val state = viewModel().state.value
        assertEquals(TalosFailure.Unauthenticated, state.failure)
        assertEquals(listOf(CertificateKind.CLIENT), state.certificates.map { it.kind })
    }

    /** No session opens for a cluster stored without a usable endpoint: its list says so, and nothing polls. */
    @Test
    fun aClusterWithAnEndpointThatIsNoAddressSaysSo() = runTest {
        harness.sessions.failures[DemoTalos.homelab.id] = TalosFailure.InvalidEndpoint("cp..lab")
        val members = viewModel()
        members.onIntent(MembersIntent.AutoRefresh(true))
        assertEquals(TalosFailure.InvalidEndpoint("cp..lab"), members.state.value.failure)
        assertFalse(members.state.value.loading)
        assertFalse(members.state.value.polls)
    }

    /** Out of reach polls on; refused for the certificate or for TLS on every endpoint pauses. */
    @Test
    fun theListPausesOnlyOnWhatRepeatsUntilFixed() = runTest {
        val members = viewModel()
        members.onIntent(MembersIntent.AutoRefresh(true))
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Unreachable("connection refused")
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.polls)
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Timeout
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.polls)
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.TlsVersionUnsupported(everyEndpoint = false, "one endpoint")
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.polls)
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Unauthenticated
        members.onIntent(MembersIntent.Refresh)
        assertFalse(members.state.value.polls)
        assertTrue(members.state.value.autoRefreshPaused)
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.TlsVersionUnsupported(everyEndpoint = true, "every endpoint")
        members.onIntent(MembersIntent.Refresh)
        assertFalse(members.state.value.polls)
        harness.homelab.failures.remove(TalosCall.MEMBERS)
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.polls)
    }

    @Test
    fun theDefaultSortIsTheRoleSoTheTableShowsTalosOrder() = runTest {
        val state = viewModel().state.value
        assertEquals(MemberSort(MemberColumn.ROLE, descending = false), state.sort)
        assertEquals(listOf("talos-cp-1", "talos-cp-2", "talos-cp-3", "talos-worker-1", "talos-worker-2"), state.hostnames())
    }

    /** A column sorts ascending first, the same column again turns it around, and ties keep Talos's order. */
    @Test
    fun aColumnSortsAndTheSameColumnTurnsItAround() = runTest {
        val members = viewModel()
        members.onIntent(MembersIntent.SortBy(MemberColumn.STATUS))
        // The worker with a warning needs attention first; the ready machines follow in their own order.
        assertEquals("talos-worker-2", members.state.value.hostnames().first())
        members.onIntent(MembersIntent.SortBy(MemberColumn.HOSTNAME))
        members.onIntent(MembersIntent.SortBy(MemberColumn.HOSTNAME))
        assertEquals(MemberSort(MemberColumn.HOSTNAME, descending = true), members.state.value.sort)
        assertEquals(listOf("talos-worker-2", "talos-worker-1", "talos-cp-3", "talos-cp-2", "talos-cp-1"), members.state.value.hostnames())
    }

    /** Rotation, resizing and process death: a new ViewModel on the same saved state sorts the same way. */
    @Test
    fun theSortSurvivesANewViewModelOnTheSameSavedState() = runTest {
        val savedState = SavedStateHandle()
        viewModel(savedState = savedState).onIntent(MembersIntent.SortBy(MemberColumn.ADDRESSES))
        viewModel(savedState = savedState).onIntent(MembersIntent.SortBy(MemberColumn.ADDRESSES))
        val again = viewModel(savedState = savedState).state.value
        assertEquals(MemberSort(MemberColumn.ADDRESSES, descending = true), again.sort)
        assertEquals("talos-worker-2", again.hostnames().first())
    }

    /**
     * A recreation, a lock and process death all keep the choices of the screen: a new ViewModel on the same saved state
     * has them. The saved state holds those choices and nothing a cluster answered.
     */
    @Test
    fun theChoicesSurviveANewViewModelAndNothingElseIsSaved() = runTest {
        val savedState = SavedStateHandle()
        viewModel(savedState = savedState).apply {
            onIntent(MembersIntent.AutoRefresh(true))
            onIntent(MembersIntent.SortBy(MemberColumn.ADDRESSES))
        }
        val again = viewModel(savedState = savedState).state.value
        assertTrue(again.autoRefresh)
        assertEquals(MemberSort(MemberColumn.ADDRESSES), again.sort)
        assertEquals(setOf("members.sort.column", "members.sort.descending", "members.autoRefresh"), savedState.keys())
    }

    /** A restart: a new ViewModel with an empty saved state opens the list in the order stored for the cluster. */
    @Test
    fun theSortChosenIsRestoredAfterARestart() = runTest {
        viewModel().apply {
            onIntent(MembersIntent.SortBy(MemberColumn.HOSTNAME))
            onIntent(MembersIntent.SortBy(MemberColumn.HOSTNAME))
        }
        assertEquals(ListSort("HOSTNAME", descending = true), harness.sorts.stored[cluster to SortedList.MEMBERS])
        val restarted = viewModel(savedState = SavedStateHandle()).state.value
        assertEquals(MemberSort(MemberColumn.HOSTNAME, descending = true), restarted.sort)
        assertEquals("talos-worker-2", restarted.hostnames().first())
    }

    /** A sort chosen while the stored one is still being read wins: the stored sort arrives late and changes nothing. */
    @Test
    fun aSortChosenBeforeTheStoredOneArrivesWins() = runTest {
        harness.sorts.stored[cluster to SortedList.MEMBERS] = ListSort("STATUS", descending = false)
        harness.sorts.hold()
        val members = viewModel(savedState = SavedStateHandle())
        members.onIntent(MembersIntent.SortBy(MemberColumn.HOSTNAME))
        harness.sorts.release()
        testScheduler.advanceUntilIdle()
        assertEquals(MemberSort(MemberColumn.HOSTNAME), members.state.value.sort)
        assertEquals(ListSort("HOSTNAME", descending = false), harness.sorts.stored[cluster to SortedList.MEMBERS])
    }

    /** Refresh on an empty or a refused list says it is asking, as it does on a list with rows. */
    @Test
    fun aRefreshOfAnEmptyOrRefusedListShowsThatItAsks() = runTest {
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.PermissionDenied("not authorized")
        val members = viewModel()
        assertFalse(members.state.value.refreshing)
        harness.homelab.hold(TalosCall.MEMBERS)
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.refreshing)
        assertTrue(members.state.value.failure is TalosFailure.PermissionDenied, "the refusal stays until the answer")
        harness.homelab.release()
        testScheduler.advanceUntilIdle()
        assertFalse(members.state.value.refreshing)
    }

    /** Each cluster keeps its own order; another cluster's list opens in the default. */
    @Test
    fun theStoredSortBelongsToItsCluster() = runTest {
        harness.sorts.stored[cluster to SortedList.MEMBERS] = ListSort("STATUS", descending = false)
        val other = viewModel(id = DemoTalos.clusters.first { it.id != cluster }.id).state.value
        assertEquals(MemberSort(), other.sort)
        assertEquals(MemberSort(MemberColumn.STATUS), viewModel().state.value.sort)
    }

    /** Nothing stored, a column this build does not know, or a store that cannot be read: the default, never a failure. */
    @Test
    fun aMissingOrUnknownOrUnreadableStoredSortIsTheDefault() = runTest {
        assertEquals(MemberSort(), viewModel().state.value.sort)
        harness.sorts.stored[cluster to SortedList.MEMBERS] = ListSort("UPTIME", descending = true)
        assertEquals(MemberSort(), viewModel().state.value.sort)
        harness.sorts.stored[cluster to SortedList.MEMBERS] = ListSort("VERSION", descending = true)
        harness.sorts.failing = true
        val state = viewModel().state.value
        assertEquals(MemberSort(), state.sort)
        assertNull(state.failure)
        // A choice still sorts while the store cannot keep it.
        viewModel().apply { onIntent(MembersIntent.SortBy(MemberColumn.ADDRESSES)) }.also {
            assertEquals(MemberSort(MemberColumn.ADDRESSES), it.state.value.sort)
        }
    }

    /** The saved state of a recreation is newer than the store: the store is not read over it. */
    @Test
    fun theSavedStateWinsOverTheStoredSort() = runTest {
        val savedState = SavedStateHandle()
        viewModel(savedState = savedState).onIntent(MembersIntent.SortBy(MemberColumn.ADDRESSES))
        harness.sorts.stored[cluster to SortedList.MEMBERS] = ListSort("STATUS", descending = true)
        assertEquals(MemberSort(MemberColumn.ADDRESSES), viewModel(savedState = savedState).state.value.sort)
    }

    @Test
    fun numbersInNamesAndAddressesSortByTheirValue() {
        assertEquals(
            listOf("10.20.0.9", "10.20.0.11", "10.20.0.100"),
            listOf("10.20.0.100", "10.20.0.11", "10.20.0.9").sortedWith(NaturalOrder),
        )
        assertEquals(listOf("node-2", "node-10"), listOf("node-10", "node-2").sortedWith(NaturalOrder))
    }

    // The way to pock8s.

    private val endpoint = KubernetesServer.of("k8s.homelab.invalid", 6443)!!

    private fun addressReads() = harness.homelab.calls.count { it.first == TalosCall.KUBERNETES_ENDPOINT }

    @Test
    fun theAddressIsAskedOnceAVisitAndNotByARefresh() = runTest {
        val members = viewModel()
        assertEquals(Pock8sBridge(Pock8sState.READY, KubernetesApi.ClusterEndpoint(endpoint)), members.state.value.bridge)
        assertEquals(1, addressReads())
        repeat(3) { members.onIntent(MembersIntent.Poll) }
        assertEquals(1, addressReads(), "a poll does not ask")
        assertEquals(4, harness.pock8s.checks, "the device is looked at again, which costs no call")
        members.onIntent(MembersIntent.Refresh)
        assertEquals(1, addressReads(), "nor does a refresh once an address was found")

        navigator.reset(Route.Home)
        navigator.drill(membersRoute)
        assertEquals(2, addressReads(), "the list opened again is a new visit")
        harness.sessions.disposeAll()
        harness.sessions.resume()
        assertEquals(1, addressReads(), "an unlock too, in its new session")
    }

    /** There is no Kubernetes behind the demo, so its list neither looks for pock8s nor asks for an address. */
    @Test
    fun theDemoSaysNothingOfPock8s() = runTest {
        harness.clusters.save(DemoTalos.homelab.copy(id = ClusterId.DEMO))
        val demo = harness.sessions.session(ClusterId.DEMO)
        DemoTalos.homelabMachines().forEach { demo.machines[it.member.node] = it }
        val members = viewModel(ClusterId.DEMO)
        assertTrue(members.state.value.rows.isNotEmpty())
        assertNull(members.state.value.bridge)
        assertEquals(0, harness.pock8s.checks)
        assertTrue(demo.calls.none { it.first == TalosCall.KUBERNETES_ENDPOINT })
    }

    /** The node's answer may name another endpoint on the next visit; nothing is kept by a version. */
    @Test
    fun theNextVisitShowsTheNewEndpoint() = runTest {
        val members = viewModel()
        val cp1 = harness.homelab.machines.getValue("10.20.0.11")
        harness.homelab.machines["10.20.0.11"] = cp1.copy(kubernetesEndpoint = null)
        harness.sessions.renew()
        assertEquals(KubernetesApi.ApiServer(KubernetesServer.of("10.20.0.11", 6443)!!), members.state.value.bridge?.api)
    }

    @Test
    fun aListThatFailedLeavesTheAddressToTheNextRefresh() = runTest {
        harness.homelab.failures[TalosCall.MEMBERS] = TalosFailure.Timeout
        val members = viewModel()
        assertNull(members.state.value.bridge)
        assertEquals(0, addressReads())
        harness.homelab.failures.clear()
        members.onIntent(MembersIntent.Refresh)
        assertEquals(endpoint, members.state.value.bridge?.api?.server)
        members.onIntent(MembersIntent.Refresh)
        assertEquals(1, addressReads())
    }

    @Test
    fun aRefreshDuringTheReadAsksAgain() = runTest {
        harness.homelab.hold(TalosCall.KUBERNETES_ENDPOINT)
        val members = viewModel()
        assertNull(members.state.value.bridge?.api)
        harness.homelab.release()
        harness.homelab.hold(TalosCall.KUBERNETES_ENDPOINT)
        members.onIntent(MembersIntent.Refresh)
        harness.homelab.release()
        assertEquals(endpoint, members.state.value.bridge?.api?.server)
    }

    /** What pock8s the device has comes with the rows, so the block takes its place at once; the address follows. */
    @Test
    fun pock8sIsKnownWithTheRowsAndTheAddressFollows() = runTest {
        harness.homelab.hold(TalosCall.KUBERNETES_ENDPOINT)
        val members = viewModel()
        assertTrue(members.state.value.rows.isNotEmpty())
        assertEquals(Pock8sBridge(Pock8sState.READY, null), members.state.value.bridge)
        members.onIntent(MembersIntent.OpenInPock8s)
        assertTrue(harness.pock8s.opened.isEmpty(), "no tap goes out before the address is known")
        harness.homelab.release()
        assertEquals(endpoint, members.state.value.bridge?.api?.server)
    }

    /** A refresh asks again while nothing was found, not while an API server stands in, and a poll never does. */
    @Test
    fun aRefreshAsksAgainOnlyWhileTheAddressIsUnknown() = runTest {
        harness.homelab.failures[TalosCall.KUBERNETES_ENDPOINT] = TalosFailure.Timeout
        val members = viewModel()
        assertEquals(KubernetesApi.Unknown, members.state.value.bridge?.api)
        harness.homelab.failures.clear()
        val before = addressReads()
        members.onIntent(MembersIntent.Poll)
        assertEquals(KubernetesApi.Unknown, members.state.value.bridge?.api)
        val cp1 = harness.homelab.machines.getValue("10.20.0.11")
        harness.homelab.machines["10.20.0.11"] = cp1.copy(kubernetesEndpoint = null)
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.bridge?.api is KubernetesApi.ApiServer)
        harness.homelab.machines["10.20.0.11"] = cp1
        members.onIntent(MembersIntent.Refresh)
        assertTrue(members.state.value.bridge?.api is KubernetesApi.ApiServer, "an API server is an answer")
        assertEquals(before + 1, addressReads())
    }

    /** No row of its own and no failure of the list: the machines' rows say what is out of reach. */
    @Test
    fun anAddressOutOfReachIsUnknownAndNoFailure() = runTest {
        harness.homelab.failures[TalosCall.KUBERNETES_ENDPOINT] = TalosFailure.Unreachable("no route to host")
        val state = viewModel().state.value
        assertEquals(KubernetesApi.Unknown, state.bridge?.api)
        assertNull(state.failure)
    }

    @Test
    fun aTapTellsPock8sTheAddressAndNothingWithoutOne() = runTest {
        val members = viewModel()
        assertTrue(harness.pock8s.opened.isEmpty(), "nothing is sent unasked")
        members.onIntent(MembersIntent.OpenInPock8s)
        assertEquals(listOf<KubernetesServer?>(endpoint), harness.pock8s.opened)

        harness.homelab.failures[TalosCall.KUBERNETES_ENDPOINT] = TalosFailure.Timeout
        harness.sessions.renew()
        members.onIntent(MembersIntent.OpenInPock8s)
        assertEquals(listOf(endpoint, null), harness.pock8s.opened)
    }

    @Test
    fun theTapShowsWhatTheDeviceHasNow() = runTest {
        val members = viewModel()
        harness.pock8s.state = Pock8sState.FOREIGN_SIGNER
        members.onIntent(MembersIntent.OpenInPock8s)
        assertEquals(Pock8sState.FOREIGN_SIGNER, members.state.value.bridge?.app)
        assertTrue(harness.pock8s.opened.isEmpty())
        harness.pock8s.state = Pock8sState.READY
        members.onIntent(MembersIntent.Refresh)
        assertEquals(Pock8sState.READY, members.state.value.bridge?.app)
    }

    @Test
    fun nothingIsSentWhileTheAppIsLocked() = runTest {
        val members = viewModel()
        harness.sessions.disposeAll()
        members.onIntent(MembersIntent.OpenInPock8s)
        assertTrue(harness.pock8s.opened.isEmpty())
        harness.sessions.resume()
        assertTrue(harness.pock8s.opened.isEmpty(), "the unlock does not send it late")
        members.onIntent(MembersIntent.OpenInPock8s)
        assertEquals(1, harness.pock8s.opened.size)
    }

    /** Stored by an import that let it through: the cluster opens, and the list names the entry. */
    @Test
    fun aStoredEntryThatNamesNoMachineIsSaid() = runTest {
        harness.clusters.save(DemoTalos.homelab.copy(nodes = listOf("10.20.0.12,10.20.0.13", "10.20.0.11")))
        val state = viewModel().state.value
        assertEquals(listOf("10.20.0.12,10.20.0.13"), state.unusableEntries)
        assertEquals(5, state.rows.size)
        assertNull(state.failure)
    }
}
