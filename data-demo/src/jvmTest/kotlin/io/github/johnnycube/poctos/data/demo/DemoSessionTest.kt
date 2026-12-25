package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.MachineApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class DemoSessionTest {
    /** Every read of the API but the logs, by name. */
    private val reads: Map<String, suspend MachineApi.(String?) -> Outcome<Any?>> = mapOf(
        "members" to { members(it) },
        "version" to { version(it) },
        "identity" to { identity(it) },
        "machineStatus" to { machineStatus(it) },
        "services" to { services(it) },
        "memory" to { memory(it) },
        "loadAverage" to { loadAverage(it) },
        "etcdMembers" to { etcdMembers(it) },
        "etcdStatus" to { etcdStatus(it) },
        "disks" to { disks(it) },
        "networkLinks" to { networkLinks(it) },
        "networkAddresses" to { networkAddresses(it) },
        "mounts" to { mounts(it) },
        "kubernetesEndpoint" to { kubernetesEndpoint(it) },
        "apiServerPort" to { apiServerPort(it, "demo-cp-1") },
    )

    @Test
    fun everyMachineAnswersEveryCallAfterAMoment() = runTest {
        val session = DemoKit(this).ownSession()
        for (machine in DemoMachine.entries) {
            for (name in listOf(machine.address, machine.address6, machine.hostname)) {
                for ((call, read) in reads) {
                    val before = testScheduler.currentTime
                    val answer = session.read(name)
                    assertTrue(testScheduler.currentTime > before, "$call has a time to be seen loading")
                    when {
                        machine.controlPlane || !call.startsWith("etcd") -> assertIs<Outcome.Success<*>>(answer, "$call of $name")
                        else -> assertIs<TalosFailure.NotFound>(assertIs<Outcome.Failure>(answer).failure, "$call of $name")
                    }
                }
            }
        }
    }

    @Test
    fun aCallWithoutANodeIsAnsweredByAnEndpointThatIsThere() = runTest {
        val kit = DemoKit(this)
        val session = kit.ownSession()
        assertEquals("demo-cp-1", session.identity(null).value().hostname)
        kit.openWindow()
        kit.confirmed(DemoMachine.CP_1, MachineAction.Reboot)
        advanceTimeBy(8.seconds)
        assertEquals("demo-cp-2", session.identity(null).value().hostname)
    }

    @Test
    fun aNodeThatIsNoneOfTheDemosIsNotFoundAndOneThatCannotBeNamedIsNotAsked() = runTest {
        val session = DemoKit(this).ownSession()
        assertIs<TalosFailure.NotFound>(assertIs<Outcome.Failure>(session.version("192.0.2.99")).failure)
        assertEquals(TalosFailure.UnaskableNode, assertIs<Outcome.Failure>(session.version("192.0.2.11,192.0.2.12")).failure)
    }

    @Test
    fun aClosedSessionAnswersNothingMore() = runTest {
        val session = DemoKit(this).ownSession()
        val waiting = launch { assertIs<Outcome.Failure>(session.members(null)) }
        runCurrent()
        session.close()
        waiting.join()
        assertIs<TalosFailure.Unreachable>(assertIs<Outcome.Failure>(session.version("demo-cp-1")).failure)
    }

    @Test
    fun oneWorkerIsInTroubleAndOlderAndTheOthersAreWell() = runTest {
        val session = DemoKit(this).ownSession()
        for (machine in DemoMachine.entries) {
            val status = session.machineStatus(machine.address).value()
            val services = session.services(machine.address).value()
            assertEquals(MachineStage.RUNNING, status.stage)
            assertEquals(machine != DemoMachine.WORKER_3, status.ready, machine.hostname)
            assertEquals(machine != DemoMachine.WORKER_3, services.none { it.health == ServiceHealth.UNHEALTHY }, machine.hostname)
            assertEquals(machine.controlPlane, services.any { it.id == "etcd" }, machine.hostname)
        }
        assertEquals("v1.14.6", session.version("demo-worker-3").value().tag)
        assertTrue(DemoMachine.entries.filter { it != DemoMachine.WORKER_3 }.all { it.release == "v1.14.7" })
    }

    @Test
    fun etcdHasThreeMembersAndOneLeader() = runTest {
        val session = DemoKit(this).ownSession()
        assertEquals(DemoMachine.controlPlanes.map { it.hostname }, session.etcdMembers(null).value().map { it.hostname })
        val seen = DemoMachine.controlPlanes.map { session.etcdStatus(it.address).value() }
        assertEquals(DemoMachine.controlPlanes.map { it.etcdId }, seen.map { it.memberId })
        assertEquals(setOf(DemoMachine.CP_1.etcdId), seen.map { it.leaderId }.toSet())
        assertTrue(seen.all { it.errors.isEmpty() })
    }

    /** pock8s has nothing to open here, and nothing says it had. */
    @Test
    fun theDemoNamesNoKubernetes() = runTest {
        val session = DemoKit(this).ownSession()
        assertNull(session.kubernetesEndpoint(null).value())
        assertNull(session.apiServerPort(null, "demo-cp-1").value())
    }

    @Test
    fun aLogStartsWithItsTailAndGrows() = runTest {
        val session = DemoKit(this).ownSession()
        val started = testScheduler.currentTime
        val lines = session.log("192.0.2.21", LogSource.Service("kubelet"), 10).take(12).toList()
        assertEquals(12, lines.map { assertIs<LogEvent.Line>(it).line.text }.toSet().size, "no two lines are the same")
        assertTrue(testScheduler.currentTime - started >= 8_000, "the last two came one after the other")
        assertEquals(1, session.log("192.0.2.21", LogSource.Service("kubelet"), 0).take(1).toList().size)
        val kernel = session.log("192.0.2.21", LogSource.Kernel, 10).take(8).toList()
        assertTrue("no machine wrote it" in assertIs<LogEvent.Line>(kernel.first()).line.text)
        val all = lines + kernel
        assertTrue(all.all { "demo" in assertIs<LogEvent.Line>(it).line.text }, "every line says what it is")
    }

    @Test
    fun aLogThatIsNotThereFails() = runTest {
        val session = DemoKit(this).ownSession()
        suspend fun failed(node: String, id: String) =
            assertIs<LogEvent.Failed>(session.log(node, LogSource.Service(id), 10).toList().single()).failure
        assertIs<TalosFailure.Server>(failed("192.0.2.21", "etcd"))
        assertIs<TalosFailure.NotFound>(failed("192.0.2.99", "kubelet"))
        assertEquals(TalosFailure.UnaskableNode, failed("192.0.2.21,192.0.2.22", "kubelet"))
    }

    /** With the lock, not with the next line. */
    @Test
    fun aLogEndsAsSoonAsTheSessionIsClosed() = runTest {
        val session = DemoKit(this).ownSession()
        val events = mutableListOf<LogEvent>()
        val following = launch { session.log("192.0.2.21", LogSource.Service("kubelet"), 5).collect { events += it } }
        advanceTimeBy(1.seconds)
        assertEquals(5, events.size)
        session.close()
        runCurrent()
        assertTrue(following.isCompleted)
        assertIs<LogEvent.Failed>(events.last())
    }

    @Test
    fun aLogEndsWhenItsMachineGoesAwayAndStartsWithTheBootAfterwards() = runTest {
        val kit = DemoKit(this)
        val session = kit.ownSession()
        kit.openWindow()
        assertIs<Outcome.Success<*>>(session.version("192.0.2.21"))
        kit.confirmed(DemoMachine.WORKER_1, MachineAction.Reboot)
        val events = session.log("192.0.2.21", LogSource.Service("kubelet"), 5).toList()
        assertIs<TalosFailure.Unreachable>(assertIs<LogEvent.Failed>(events.last()).failure)
        advanceTimeBy(1.minutes)
        val kernel = session.log("192.0.2.21", LogSource.Kernel, 5).take(7).toList().map { assertIs<LogEvent.Line>(it).line.text }
        assertTrue("2026-12-05T10:00:2" in kernel.first(), kernel.first())
    }

    /** The demo looks the same whenever it is looked at: no date is written down anywhere. */
    @Test
    fun aClockTenYearsLaterShowsTheSameDemo() = runTest {
        val today = Instant.parse("2026-12-05T10:00:00Z")
        val later = today + 3652.days
        suspend fun look(at: Instant): Pair<List<Any?>, List<String>> {
            val kit = DemoKit(this, at)
            val begin = kit.clock.now()
            val session = kit.ownSession()
            val answers = DemoMachine.entries.flatMap { machine ->
                reads.filterKeys { it != "services" }.map { (_, read) -> session.read(machine.address) } +
                    session.services(machine.address).value().map { it.copy(lastHealthChange = null) to it.lastHealthChange?.minus(begin) }
            }
            val lines = session.log("demo-cp-1", LogSource.Service("etcd"), 5).take(5).toList()
            return answers to lines.map { assertIs<LogEvent.Line>(it).line.text }
        }
        val (answers, lines) = look(today)
        val (answersLater, linesLater) = look(later)
        assertEquals(answers.map { normal(it) }, answersLater.map { normal(it) })
        assertTrue(lines.all { "2026-12-05" in it } && linesLater.none { "2026" in it }, "$linesLater")
        assertFalse(lines == linesLater)
    }

    /** Without the raft index, which counts on. */
    private fun normal(answer: Any?): Any? = when (answer) {
        is Outcome.Success<*> -> when (val value = answer.value) {
            is EtcdMemberStatus -> value.copy(raftIndex = 0)
            else -> value
        }
        else -> answer
    }

    @Test
    fun theSessionIsTheDemos() = runTest { assertEquals(ClusterId.DEMO, DemoKit(this).ownSession().clusterId) }
}
