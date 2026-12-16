package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.MachineApi
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.write.EtcdRisk
import io.github.johnnycube.poctos.domain.usecase.write.FollowMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.FollowStep
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.WriteDecisions
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.domain.write.WriteTicket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.FixMethodOrder
import org.junit.runners.MethodSorters
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/**
 * poctos beside a machine that really reboots and shuts down: the throwaway one of talos-kmp's `compatibility/talos_vm.py`
 * (`POCTOS_IT_VM` names its directory; skipped without it). poctos only reads here. The writes are sent by talos-kmp's
 * `LiveVmWriteTest`, behind the one guard that knows this machine; [LiveWriteGuard] lets poctos's own writes go to docker
 * alone, as before.
 *
 * - What the app does with the only control plane node: the plan is refused, the send sends nothing. The session's write
 *   port records and would fail the test; it has no way to the machine.
 * - What [FollowMachineWrite] says, poll by poll, while the machine goes and comes back. Start this test first, then
 *   talos-kmp's: it follows each write that test notes in `writes.log`, until the shutdown, and then waits for the machine to
 *   be powered on again (`talos_vm.py start`, only once this test says OFF: that takes 30 seconds out of reach).
 *
 * ```
 * POCTOS_IT_VM=/tmp/w1 ./gradlew --no-build-cache :data-talos:jvmTest --rerun --tests '*LiveVmFollowTest*' -i
 * ```
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class LiveVmFollowTest {
    /** The session of the machine: its real reads, and a write port that only records. */
    private class Reading(private val id: ClusterId, private val api: MachineApi) : ClusterSessions {
        val tickets = mutableListOf<WriteTicket>()

        private val session = object : ClusterSession, MachineApi by api {
            override val clusterId = id
            override val writes = object : MachineWrites {
                override suspend fun send(ticket: WriteTicket): WriteResult {
                    tickets += ticket
                    return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
                }
            }
        }

        override val live = MutableStateFlow(listOf<ClusterSession>(session))
        override val revision = MutableStateFlow(0L)

        override suspend fun open(id: ClusterId): Outcome<ClusterSession> = Outcome.Success(session)

        override suspend fun dispose(id: ClusterId) = Unit

        override suspend fun renew() = Unit

        override suspend fun whileUnlocked(work: suspend CoroutineScope.() -> Unit) = coroutineScope(work)

        override suspend fun disposeAll() = Unit

        override suspend fun resume() = Unit
    }

    private fun say(text: String) = println("W1 ${java.time.LocalTime.now()} poctos: $text")

    private suspend fun MachineApi.onlyMember(): ClusterMember = (members(null) as Outcome.Success).value.single()

    @Test
    fun aTheOnlyControlPlaneNodeGetsNoWrite() = runBlocking<Unit> {
        LiveCluster.vm().use { vm ->
            val member = vm.read.api.onlyMember()
            val cluster = Fixtures.cluster(roles = TalosRoles(setOf(TalosRole.ADMIN)))
            val repository = FakeClusterRepository(listOf(cluster))
            val reauth = FakeReauth()
            val authority = TestWriteAuthority(TimeSource.Monotonic, verifier = reauth, clusters = repository)
            val sessions = Reading(cluster.id, vm.read.api)
            val log = FakeActionLog()
            val seen = SeenLeaving()
            val plan = PlanMachineWrite(repository, sessions, authority.window, log, seen, Clock.System)
            val send = authority.sendMachineWrite(repository, sessions, log, seen, Clock.System, SequentialIds())
            val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(cluster.id)) as Outcome.Success).value
            assertIs<OpenWriteWindow.Result.Opened>(authority.openWriteWindow(cluster.id, proof))
            val target = WriteTarget(member.node, member.hostname, controlPlane = true)
            for (action in listOf(MachineAction.Reboot, MachineAction.Shutdown)) {
                val planned = plan(cluster.id, target, action.kind)
                val confirmation = when (val friction = WriteDecisions.friction(action.kind, target)) {
                    is WriteFriction.TypedHostname -> Confirmation.Typed(friction.hostname)
                }
                val sent = send(cluster.id, target, action, confirmation)
                say("${action.kind} of ${member.hostname} (${member.node}): plan $planned, send $sent, log ${log.all.last().outcome}")
                assertEquals(WritePlan.Refused(EtcdRisk.OnlyControlPlane), planned)
                assertEquals(WriteResult.NotSent(NotSentReason.ETCD_QUORUM), sent)
                assertEquals(ActionOutcome.NOT_SENT, log.all.last().outcome)
            }
            assertEquals(emptyList(), sessions.tickets, "no ticket reached the write port")
        }
    }

    @Test
    fun bFollowsEveryWriteUntilTheShutdown() = runBlocking<Unit> {
        LiveCluster.vm().use { vm ->
            val node = vm.read.api.onlyMember().node
            val cluster = Fixtures.cluster()
            val holds = MachineHolds(FakeActionLog(), Clock.System, TimeSource.Monotonic)
            val follow = FollowMachineWrite(Reading(cluster.id, vm.read.api), TimeSource.Monotonic, SeenLeaving(), Clock.System, holds)
            var followed = vm.writes().size
            do {
                val write = withTimeout(20.minutes) {
                    while (vm.writes().size <= followed) delay(50.milliseconds)
                    vm.writes()[followed]
                }
                val action = if (write.startsWith("shutdown")) MachineActionKind.SHUTDOWN else MachineActionKind.REBOOT
                say("follows: $write")
                val start = follow.start(action)
                var last: FollowState = start
                // Until its end, or until another write went out: the app then follows that one. "Off" is this test's end; the
                // app looks on until 10 minutes have passed.
                follow(cluster.id, node, start).takeWhile { vm.writes().size == followed + 1 && last.step != FollowStep.OFF }.collect { state ->
                    say(
                        "  +${start.startedAt.elapsedNow().inWholeMilliseconds} ms ${state.step} stage=${state.status?.stage} " +
                            "ready=${state.status?.ready} unmet=${state.status?.unmetConditions?.map { it.name }} " +
                            "failure=${state.failure?.let { it::class.simpleName }}",
                    )
                    last = state
                }
                say("ends with ${last.step} after ${start.startedAt.elapsedNow()}")
                followed++
                val end = if (action == MachineActionKind.SHUTDOWN) FollowStep.OFF else FollowStep.BACK
                if (vm.writes().size == followed) assertEquals(end, last.step)
            } while (action != MachineActionKind.SHUTDOWN)

            // Powered on again: the same session, as the app keeps it.
            withTimeout(20.minutes) {
                var before = ""
                while (true) {
                    val answer = vm.read.api.machineStatus(node)
                    val now = when (answer) {
                        is Outcome.Success -> "${answer.value.stage} ready=${answer.value.ready}"
                        is Outcome.Failure -> "${answer.failure::class.simpleName}"
                    }
                    if (now != before) say("after the shutdown: $now")
                    before = now
                    if (answer is Outcome.Success && answer.value.stage == MachineStage.RUNNING && answer.value.ready) break
                    delay(FollowMachineWrite.POLL)
                }
            }
        }
    }
}
