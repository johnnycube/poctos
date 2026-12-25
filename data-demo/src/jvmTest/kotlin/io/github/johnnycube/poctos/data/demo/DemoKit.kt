package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.session.DefaultClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessionFactory
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import io.github.johnnycube.poctos.domain.usecase.write.FollowMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.ShownWrite
import kotlinx.coroutines.test.TestScope
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/** The wall clock of a test, moved by its scheduler, as the durations are. */
internal class SchedulerClock(private val scope: TestScope, private val start: Instant = Instant.parse("2026-12-05T10:00:00Z")) : Clock {
    override fun now(): Instant = start + scope.testScheduler.currentTime.milliseconds
}

/** The demo behind the app's real session gate, write window and send use case, over the test's time. */
internal class DemoKit(scope: TestScope, start: Instant = Instant.parse("2026-12-05T10:00:00Z")) {
    val clock = SchedulerClock(scope, start)
    val time = scope.testScheduler.timeSource
    val row = DemoClusterRow().addedAt(clock.now())
    val clusters = FakeClusterRepository(listOf(row))
    val vault = FakeCredentialVault()
    val network = FakeLocalNetworkAccess()
    val gateway = FakeClusterSessionFactory()
    val reauth = FakeReauth()
    val authority = TestWriteAuthority(time, verifier = reauth, clusters = clusters)
    val factory = DemoSessionFactory(gateway, authority.window, clock, time)
    val sessions = DefaultClusterSessions(factory, clusters, vault, CheckLocalNetwork(network))
    val database = FakeActionLog()
    val log = DemoActionLog(database)
    val seen = SeenLeaving()
    val holds = MachineHolds(log, clock, time)
    val plan = PlanMachineWrite(clusters, sessions, authority.window, log, seen, clock)
    val send = authority.sendMachineWrite(clusters, sessions, log, seen, clock, SequentialIds("attempt-"), holds)
    val follow = FollowMachineWrite(sessions, time, seen, clock, holds)

    suspend fun session(): ClusterSession = sessions.open(ClusterId.DEMO).value()

    /** A session of the demo without the registry, as the factory makes it. */
    suspend fun ownSession(): ManagedClusterSession =
        factory.create(row) { error("the demo asked for an identity") }.value()

    suspend fun openWindow(cluster: ClusterId = ClusterId.DEMO, of: TestWriteAuthority = authority, from: FakeReauth = reauth) {
        val proof = from.authenticate(ReauthPurpose.OpenWriteWindow(cluster)).value()
        assertIs<OpenWriteWindow.Result.Opened>(of.openWriteWindow(cluster, proof))
    }

    /** A write as the app sends it, with the name typed in full. */
    suspend fun confirmed(machine: DemoMachine, action: MachineAction): WriteResult {
        val target = target(machine)
        return send(ClusterId.DEMO, target, action, Confirmation.Typed(machine.hostname, ShownWrite(ClusterId.DEMO, target, action.kind)))
    }

    suspend fun planned(machine: DemoMachine, action: MachineActionKind = MachineActionKind.REBOOT) =
        plan(ClusterId.DEMO, target(machine), action)

    fun target(machine: DemoMachine) = WriteTarget(machine.address, machine.hostname, machine.controlPlane)

    fun write(machine: DemoMachine, action: MachineAction = MachineAction.Reboot) = MachineWrite(machine.address, action)
}

internal fun <T> Outcome<T>.value(): T = assertIs<Outcome.Success<T>>(this).value
