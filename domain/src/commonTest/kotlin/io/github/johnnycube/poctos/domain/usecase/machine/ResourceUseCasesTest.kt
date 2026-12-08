package io.github.johnnycube.poctos.domain.usecase.machine

import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.TalosCall
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LoadDisksTest {
    private val cluster = DemoTalos.homelab
    private val sessions = FakeClusterSessions().apply { DemoTalos.script(cluster.id, session(cluster.id)) }

    @Test
    fun theDisksAreAskedOfTheNode() = runTest {
        val disks = (LoadDisks(sessions)(cluster.id, "10.20.0.21") as Outcome.Success).value
        assertEquals(listOf("nvme0n1", "sda"), disks.map { it.id })
        assertEquals(TalosCall.DISKS to "10.20.0.21", sessions.session(cluster.id).calls.single())
    }

    @Test
    fun anOlderTalosWithoutTheTypeFailsCalmly() = runTest {
        sessions.session(cluster.id).failures[TalosCall.DISKS] = TalosFailure.UnknownResourceType("Disks.block.talos.dev")
        assertEquals(
            Outcome.Failure(TalosFailure.UnknownResourceType("Disks.block.talos.dev")),
            LoadDisks(sessions)(cluster.id, "10.20.0.21"),
        )
    }

    @Test
    fun aGateFailureIsTheAnswer() = runTest {
        sessions.failures[cluster.id] = TalosFailure.VaultLocked
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), LoadDisks(sessions)(cluster.id, "10.20.0.21"))
    }
}

class LoadNetworkTest {
    private val cluster = DemoTalos.homelab
    private val sessions = FakeClusterSessions().apply { DemoTalos.script(cluster.id, session(cluster.id)) }

    @Test
    fun linksAndAddressesAreAskedAtOnce() = runTest {
        val network = (LoadNetwork(sessions)(cluster.id, "10.20.0.21") as Outcome.Success).value
        assertTrue(network.links.getOrNull()!!.any { it.id == "eth0" })
        assertTrue(network.addresses.getOrNull()!!.any { it.address == "10.20.0.21/24" })
        assertEquals(setOf(TalosCall.LINKS, TalosCall.ADDRESSES), sessions.session(cluster.id).calls.map { it.first }.toSet())
    }

    @Test
    fun aRefusedCallFailsOnlyItsPart() = runTest {
        sessions.session(cluster.id).failures[TalosCall.ADDRESSES] = TalosFailure.PermissionDenied("not authorized")
        val network = (LoadNetwork(sessions)(cluster.id, "10.20.0.21") as Outcome.Success).value
        assertIs<Outcome.Success<*>>(network.links)
        assertEquals(Outcome.Failure(TalosFailure.PermissionDenied("not authorized")), network.addresses)
    }
}

class LoadMountsTest {
    private val cluster = DemoTalos.homelab
    private val sessions = FakeClusterSessions().apply { DemoTalos.script(cluster.id, session(cluster.id)) }

    @Test
    fun mountsAreSortedByWhereTheyAreMounted() = runTest {
        val machine = sessions.session(cluster.id).machines.getValue("10.20.0.21")
        sessions.session(cluster.id).machines["10.20.0.21"] = machine.copy(
            mounts = listOf(
                Mount("/var/log", "", "/var/log", "none", "/var/log", readOnly = false, encrypted = false),
                Mount("EPHEMERAL", "/dev/sda6", "/var", "xfs", "EPHEMERAL", readOnly = false, encrypted = false),
            ),
        )
        val mounts = (LoadMounts(sessions)(cluster.id, "10.20.0.21") as Outcome.Success).value
        assertEquals(listOf("/var", "/var/log"), mounts.map { it.target })
    }

    /** As the machine's own loads: an answer that comes after a lock reaches no screen. */
    @Test
    fun noAnswerReachesACancelledCaller() = runTest {
        val session = sessions.session(cluster.id)
        session.hold()
        session.ignoresCancellation = true
        val answers = mutableListOf<Outcome<*>>()
        val callers = Job()
        launch(callers) { answers += LoadMounts(sessions)(cluster.id, "10.20.0.21") }
        launch(callers) { answers += LoadDisks(sessions)(cluster.id, "10.20.0.21") }
        launch(callers) { answers += LoadNetwork(sessions)(cluster.id, "10.20.0.21") }
        launch(callers) { answers += LoadEtcdStatus(sessions)(cluster.id, "10.20.0.11") }
        launch(callers) { answers += LoadEtcdMembers(sessions)(cluster.id, "10.20.0.11") }
        runCurrent()
        callers.cancel()
        session.release()
        runCurrent()
        assertTrue(answers.isEmpty(), "answered: $answers")
    }
}

class LoadEtcdStatusTest {
    private val cluster = DemoTalos.homelab
    private val sessions = FakeClusterSessions().apply { DemoTalos.script(cluster.id, session(cluster.id)) }

    @Test
    fun theStatusIsAskedOfTheOneNode() = runTest {
        assertTrue(LoadEtcdStatus(sessions)(cluster.id, "10.20.0.12").getOrNull()!!.memberId != 0UL)
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.ETCD_STATUS to "10.20.0.12"), sessions.session(cluster.id).calls)
    }

    @Test
    fun aRefusedCallIsItsFailure() = runTest {
        sessions.session(cluster.id).failures[TalosCall.ETCD_STATUS] = TalosFailure.PermissionDenied("not authorized")
        assertIs<Outcome.Failure>(LoadEtcdStatus(sessions)(cluster.id, "10.20.0.12"))
    }
}

class LoadEtcdMembersTest {
    private val cluster = DemoTalos.homelab
    private val sessions = FakeClusterSessions().apply { DemoTalos.script(cluster.id, session(cluster.id)) }

    @Test
    fun theMemberListIsAskedOfTheOneNode() = runTest {
        assertEquals(3, LoadEtcdMembers(sessions)(cluster.id, "10.20.0.12").getOrNull()?.size)
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.ETCD_MEMBERS to "10.20.0.12"), sessions.session(cluster.id).calls)
    }

    @Test
    fun aRefusedCallIsItsFailure() = runTest {
        sessions.session(cluster.id).failures[TalosCall.ETCD_MEMBERS] = TalosFailure.PermissionDenied("not authorized")
        assertIs<Outcome.Failure>(LoadEtcdMembers(sessions)(cluster.id, "10.20.0.12"))
    }
}
