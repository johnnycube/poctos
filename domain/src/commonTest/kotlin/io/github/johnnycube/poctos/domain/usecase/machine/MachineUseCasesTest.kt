package io.github.johnnycube.poctos.domain.usecase.machine

import io.github.johnnycube.poctos.domain.model.ClusterId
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
}
