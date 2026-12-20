package io.github.johnnycube.poctos.domain.usecase.machine

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeMachine
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class MachineUseCasesTest {
    private val cluster = DemoTalos.homelab
    private val sessions = FakeClusterSessions().apply { DemoTalos.script(cluster.id, session(cluster.id)) }
    private val session get() = sessions.session(cluster.id)

    @Test
    fun membersComeFromTheDefaultNodeControlPlaneFirst() = runTest {
        val members = (LoadMembers(sessions, FakeClusterRepository(listOf(cluster)))(cluster.id) as Outcome.Success).value
        assertEquals(
            listOf("talos-cp-1", "talos-cp-2", "talos-cp-3", "talos-worker-1", "talos-worker-2"),
            members.map { it.hostname },
        )
        assertEquals(TalosCall.MEMBERS to "10.20.0.11", session.calls.single())
    }

    /** What a node may say of itself only. */
    private val faults = listOf(
        TalosFailure.Server("INTERNAL", "rpc error"),
        TalosFailure.Protocol("not a member list"),
        TalosFailure.Unexpected("closed"),
        TalosFailure.NotFound("no such resource"),
        TalosFailure.UnknownResourceType("Members.cluster.talos.dev"),
    )

    private fun askedForMembers() = session.calls.filter { it.first == TalosCall.MEMBERS }.map { it.second }

    private suspend fun TestScope.membersOf(nodes: List<String>): Pair<Outcome<List<ClusterMember>>, Duration> {
        val before = testScheduler.currentTime
        val answer = LoadMembers(sessions, FakeClusterRepository(listOf(cluster.copy(nodes = nodes))))(cluster.id)
        return answer to (testScheduler.currentTime - before).milliseconds
    }

    private fun dead(vararg nodes: String, failure: TalosFailure = TalosFailure.Unreachable("no route to host")) = nodes.forEach {
        session.machines[it] = session.machines.getValue(it).copy(failures = mapOf(TalosCall.MEMBERS to failure))
    }

    @Test
    fun theNextNodeIsAskedWhenTheFirstIsOutOfReach() = runTest {
        dead("10.20.0.11")
        val (members, took) = membersOf(listOf("10.20.0.11", "10.20.0.12", "10.20.0.13"))
        assertEquals(5, members.getOrNull()?.size)
        assertEquals(listOf<String?>("10.20.0.11", "10.20.0.12"), askedForMembers())
        assertEquals(Duration.ZERO, took)
    }

    @Test
    fun theEndpointItselfIsAskedWhenEveryNodeIsOutOfReach() = runTest {
        dead("10.20.0.12", "10.20.0.13")
        val (members) = membersOf(listOf("10.20.0.12", "10.20.0.13"))
        assertEquals(5, members.getOrNull()?.size)
        assertEquals(listOf("10.20.0.12", "10.20.0.13", null), askedForMembers())
    }

    /** A machine that is off says nothing at all; its call would end after ten seconds. */
    @Test
    fun aSilentNodeHoldsTheListForThreeSeconds() = runTest {
        session.hold(TalosCall.MEMBERS, nodes = setOf("10.20.0.11"))
        val (members, took) = membersOf(listOf("10.20.0.11", "10.20.0.12"))
        assertEquals(5, members.getOrNull()?.size)
        assertEquals(LoadMembers.WAITS, took)
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.MEMBERS to "10.20.0.11"), session.cancelled, "nothing goes on")
    }

    /** A slow node is still waited for while the next one is asked, and nobody else is. */
    @Test
    fun aSlowFirstNodeStillAnswers() = runTest {
        session.hold(TalosCall.MEMBERS, nodes = setOf("10.20.0.11"))
        dead("10.20.0.12", "10.20.0.13")
        // The endpoint answers as the first machine left, which is out of reach too: only the slow node has the list.
        session.machines["10.20.0.11"] = session.machines.remove("10.20.0.11")!!
        launch {
            delay(4.seconds)
            session.release()
        }
        val (members, took) = membersOf(listOf("10.20.0.11", "10.20.0.12", "10.20.0.13"))
        assertEquals(5, members.getOrNull()?.size)
        assertEquals(4.seconds, took)
        assertEquals(listOf("10.20.0.11", "10.20.0.12", "10.20.0.13", null), askedForMembers())
    }

    /**
     * A refusal is an answer: the same certificate is refused by the next node too. So is an endpoint that does not prove to be
     * this cluster's, and what keeps the app from asking at all, as a vault that is locked.
     */
    @Test
    fun aRefusalEndsIt() = runTest {
        listOf(
            TalosFailure.PermissionDenied("not authorized"),
            TalosFailure.Unauthenticated,
            TalosFailure.ServerNameMismatch("talos.example.com", listOf("10.20.0.11"), everyEndpoint = true),
            TalosFailure.ServerNameMismatch("talos.example.com", listOf("10.20.0.11"), everyEndpoint = false),
            TalosFailure.TlsVersionUnsupported(everyEndpoint = true),
            TalosFailure.TlsVersionUnsupported(everyEndpoint = false),
            TalosFailure.LocalNetworkDenied("10.20.0.11", LocalNetworkPermission.DENIED),
            TalosFailure.VaultLocked,
            TalosFailure.AuthenticationCancelled,
            TalosFailure.ClientKeyUnreadable,
            TalosFailure.InvalidEndpoint("cp..lab"),
        ).forEach { refusal ->
            session.calls.clear()
            dead("10.20.0.11", failure = refusal)
            assertEquals(Outcome.Failure(refusal), membersOf(listOf("10.20.0.11", "10.20.0.12")).first)
            assertEquals(listOf<String?>("10.20.0.11"), askedForMembers())
        }
    }

    /** A fault of one node says nothing about the others: the next one is asked, as for a node out of reach. */
    @Test
    fun aFaultOfOneNodeDoesNotHideTheOthers() = runTest {
        faults.forEach { fault ->
            session.calls.clear()
            dead("10.20.0.11", failure = fault)
            val (members, took) = membersOf(listOf("10.20.0.11", "10.20.0.12"))
            assertEquals(5, members.getOrNull()?.size, "$fault")
            assertEquals(listOf<String?>("10.20.0.11", "10.20.0.12"), askedForMembers())
            assertEquals(Duration.ZERO, took)
        }
    }

    /** A refusal after a fault, or after a node out of reach, ends it too. */
    @Test
    fun aRefusalOfALaterNodeEndsIt() = runTest {
        dead("10.20.0.11", failure = faults.first())
        dead("10.20.0.12", failure = TalosFailure.Unauthenticated)
        val (failure) = membersOf(listOf("10.20.0.11", "10.20.0.12", "10.20.0.13"))
        assertEquals(TalosFailure.Unauthenticated, failure.failureOrNull())
        assertEquals(listOf<String?>("10.20.0.11", "10.20.0.12"), askedForMembers())
    }

    /** When all fail, what one node said is more than that the others are out of reach. */
    @Test
    fun ofAllFailuresTheOneThatSaysMostIsShown() = runTest {
        dead("10.20.0.11", "10.20.0.13")
        dead("10.20.0.12", failure = faults.first())
        assertEquals(faults.first(), membersOf(listOf("10.20.0.11", "10.20.0.12", "10.20.0.13")).first.failureOrNull())
    }

    /** Also when the others say nothing until nobody is waited for any longer. */
    @Test
    fun aFaultIsShownWhenTheOthersStaySilent() = runTest {
        session.hold(TalosCall.MEMBERS, nodes = setOf("10.20.0.12", null))
        dead("10.20.0.11", failure = faults.first())
        val (failure, took) = membersOf(listOf("10.20.0.11", "10.20.0.12"))
        assertEquals(faults.first(), failure.failureOrNull())
        assertEquals(20.seconds, took)
    }

    /** A node that just booted knows nobody yet. */
    @Test
    fun anEmptyListIsAskedOn() = runTest {
        session.machines["10.20.0.11"] = session.machines.getValue("10.20.0.11").copy(discovered = emptyList())
        val (members, took) = membersOf(listOf("10.20.0.11", "10.20.0.12"))
        assertEquals(5, members.getOrNull()?.size)
        assertEquals(listOf<String?>("10.20.0.11", "10.20.0.12"), askedForMembers())
        assertEquals(Duration.ZERO, took)
    }

    private fun knowsNobody(vararg nodes: String) = nodes.forEach {
        session.machines[it] = session.machines.getValue(it).copy(discovered = emptyList())
    }

    @Test
    fun anEmptyListIsTheAnswerWhenEveryNodeAskedGivesOne() = runTest {
        knowsNobody("10.20.0.11", "10.20.0.12")
        assertEquals(Outcome.Success(emptyList()), membersOf(listOf("10.20.0.12", "10.20.0.11")).first)
        assertEquals(listOf("10.20.0.12", "10.20.0.11", null), askedForMembers())
        assertEquals(Outcome.Success(emptyList()), membersOf(emptyList()).first)
    }

    /**
     * In an outage one node that just booted must not make a cluster without machines of it. Not "None of them answered" either,
     * since that one did.
     */
    @Test
    fun anEmptyListHidesNoFailure() = runTest {
        val refused = TalosFailure.Unreachable("connection refused")
        // The endpoint answers as the first machine, with an empty list too.
        knowsNobody("10.20.0.11")
        dead("10.20.0.12", failure = refused)
        assertEquals(Outcome.Failure(refused), membersOf(listOf("10.20.0.11", "10.20.0.12")).first)
        dead("10.20.0.13", failure = faults.first())
        val nodes = listOf("10.20.0.12", "10.20.0.11", "10.20.0.13")
        assertEquals(Outcome.Failure(faults.first()), membersOf(nodes).first, "the one that says most")
        session.hold(TalosCall.MEMBERS, nodes = setOf("10.20.0.12"))
        val (silent, took) = membersOf(listOf("10.20.0.11", "10.20.0.12"))
        assertEquals(Outcome.Failure(TalosFailure.Timeout), silent)
        assertEquals(LoadMembers.AT_MOST, took)
    }

    /** As a number: the screen asks every 30 seconds, and a list that is still being asked for would hold that up. */
    @Test
    fun nobodyIsWaitedForLongerThanTwentySeconds() = assertEquals(20.seconds, LoadMembers.AT_MOST)

    @Test
    fun whenNobodyAnswersTheFailureNamesWhoWasAsked() = runTest {
        session.failures[TalosCall.MEMBERS] = TalosFailure.Timeout
        dead("10.20.0.11")
        val (failure) = membersOf(listOf("10.20.0.11", "10.20.0.12", "10.20.0.11"))
        assertEquals(
            TalosFailure.NoNodeAnswered(listOf("10.20.0.11", "10.20.0.12"), TalosFailure.Timeout),
            failure.failureOrNull(),
        )
    }

    /** Without a node in the talosconfig only the endpoint is asked, and its failure is the whole story. */
    @Test
    fun aClusterWithoutNodesKeepsThePlainFailure() = runTest {
        val refused = TalosFailure.Unreachable("connection refused")
        session.failures[TalosCall.MEMBERS] = refused
        assertEquals(Outcome.Failure(refused), membersOf(emptyList()).first)
        assertEquals(listOf<String?>(null), askedForMembers())
    }

    @Test
    fun aClusterThatSaysNothingIsGivenUpInTime() = runTest {
        session.hold(TalosCall.MEMBERS)
        val (failure, took) = membersOf((1..30).map { "10.20.1.$it" })
        assertEquals(LoadMembers.AT_MOST, took)
        assertEquals(
            TalosFailure.NoNodeAnswered((1..LoadMembers.NODES_ASKED).map { "10.20.1.$it" }, TalosFailure.Timeout),
            failure.failureOrNull(),
        )
        assertEquals(null, askedForMembers().last(), "the endpoint had its turn")
        assertEquals(0, session.inFlight)
    }

    @Test
    fun membersOfAnUnknownClusterFail() = runTest {
        assertEquals(
            Outcome.Failure(TalosFailure.UnknownCluster(ClusterId("x"))),
            LoadMembers(sessions, FakeClusterRepository())(ClusterId("x")),
        )
    }

    @Test
    fun aGateFailureIsTheAnswer() = runTest {
        sessions.failures[cluster.id] = TalosFailure.VaultLocked
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), LoadMachineStatus(sessions)(cluster.id, "10.20.0.11"))
    }

    @Test
    fun theStatusOfOneNodeIsAskedOfThatNode() = runTest {
        val status = LoadMachineStatus(sessions)(cluster.id, "10.20.0.22")
        assertEquals(false, (status as Outcome.Success).value.ready)
        assertEquals(TalosCall.MACHINE_STATUS to "10.20.0.22", session.calls.single())
    }

    @Test
    fun aControlPlaneNodeAlsoAnswersAboutEtcd() = runTest {
        val detail = (LoadMachine(sessions)(cluster.id, "10.20.0.11", controlPlane = true) as Outcome.Success).value
        assertEquals("v1.14.7", detail.version.getOrNull()?.tag)
        assertEquals(3, detail.etcd?.members?.getOrNull()?.size)
        assertTrue(detail.etcd?.status?.getOrNull()?.isLeader == true)
        assertEquals(setOf("10.20.0.11"), session.calls.map { it.second }.toSet())
    }

    @Test
    fun aWorkerIsNotAskedAboutEtcd() = runTest {
        val detail = (LoadMachine(sessions)(cluster.id, "10.20.0.21", controlPlane = false) as Outcome.Success).value
        assertNull(detail.etcd)
        assertTrue(session.calls.none { it.first == TalosCall.ETCD_MEMBERS || it.first == TalosCall.ETCD_STATUS })
    }

    @Test
    fun oneFailingCallFailsOnlyItsPart() = runTest {
        session.machines["10.20.0.21"] = FakeMachine(
            member = Fixtures.member("talos-worker-1", "10.20.0.21", MachineType.WORKER),
            failures = mapOf(TalosCall.SERVICES to TalosFailure.PermissionDenied("not authorized")),
        )
        val detail = (LoadMachine(sessions)(cluster.id, "10.20.0.21", controlPlane = false) as Outcome.Success).value
        assertEquals(Outcome.Failure(TalosFailure.PermissionDenied("not authorized")), detail.services)
        assertTrue(detail.memory is Outcome.Success)
        assertTrue(detail.status is Outcome.Success)
    }

    /**
     * A gateway that cannot stop its calls and answers on the caller's own thread after the caller was cancelled: the
     * answers stop at the use cases, so no screen gets them.
     */
    @Test
    fun noUseCaseHandsAnAnswerToACancelledCaller() = runTest {
        session.hold()
        session.ignoresCancellation = true
        val answers = mutableListOf<Outcome<*>>()
        val callers = Job()
        launch(callers) { answers += LoadMembers(sessions, FakeClusterRepository(listOf(cluster)))(cluster.id) }
        launch(callers) { answers += LoadMachineStatus(sessions)(cluster.id, "10.20.0.11") }
        launch(callers) { answers += LoadMachine(sessions)(cluster.id, "10.20.0.11", controlPlane = true) }
        runCurrent()
        callers.cancel()
        session.release()
        runCurrent()
        assertTrue(answers.isEmpty(), "answered: $answers")
        assertFalse(callers.children.any { it.isActive })
    }

    /** An older import let such an entry through: the others are asked, at last the endpoint, and nobody waits for it. */
    @Test
    fun anEntryThatNamesNoMachineIsNotAsked() = runTest {
        assertEquals(5, membersOf(listOf("10.20.0.12,10.20.0.13", "10.20.0.11")).first.getOrNull()?.size)
        assertEquals(5, membersOf(listOf("10.20.0.12,10.20.0.13")).first.getOrNull()?.size)
        assertEquals(listOf("10.20.0.11", null), askedForMembers())
    }

    /** The bound is for nodes that may be silent: entries that name nobody leave the good one behind them its turn. */
    @Test
    fun entriesThatNameNoMachineDoNotUseUpTheBound() = runTest {
        val bad = (1..LoadMembers.NODES_ASKED).map { "10.0.0.$it,10.0.1.$it" }
        assertEquals(5, membersOf(bad + "10.20.0.12").first.getOrNull()?.size)
        assertEquals(listOf<String?>("10.20.0.12"), askedForMembers())
    }
}
