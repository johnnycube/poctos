package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.ShownWrite
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlin.time.TimeSource

/**
 * The pieces of the write use cases: an admin cluster `lab` with the demo homelab's machines, and a write authority of
 * the kit's own, whose window reads [clusters] and redeems [reauth]'s proofs.
 */
class WriteKit(roles: TalosRole = TalosRole.ADMIN, timeSource: TimeSource.WithComparableMarks? = null) {
    val time = TestTime()
    val cluster = Fixtures.cluster(id = "lab", name = "homelab", roles = Fixtures.roles(roles))
    val clusters = FakeClusterRepository(listOf(cluster))
    val sessions = FakeClusterSessions { _, session -> DemoTalos.homelabMachines().forEach { session.machines[it.member.node] = it } }
    val session get() = sessions.session(cluster.id)
    val log = FakeActionLog()
    val seen = SeenLeaving()
    val reauth = FakeReauth()
    val ids = SequentialIds("attempt-")
    val authority = TestWriteAuthority(timeSource ?: time, verifier = reauth, clusters = clusters)
    val window: WriteWindow = authority.window
    val holds = MachineHolds(log, time, timeSource ?: time)

    /** The send use case on the kit's authority; [clusters] and [sessions] are its own, as the app's are. */
    fun send(clusters: ClusterRepository = this.clusters, sessions: ClusterSessions = this.sessions): SendMachineWrite =
        authority.sendMachineWrite(clusters, sessions, log, seen, time, ids, holds)

    fun openWindow() {
        checkNotNull(window.open(cluster.id, window.lockEpoch))
    }

    companion object {
        val worker = WriteTarget("10.20.0.21", "talos-worker-1", controlPlane = false)
        val controlPlane = WriteTarget("10.20.0.11", "talos-cp-1", controlPlane = true)
    }
}

/** The confirmation that a sheet for this very write makes once [text] is typed in it. */
fun typed(
    cluster: ClusterId,
    target: WriteTarget,
    action: MachineAction,
    text: String = target.hostname,
    acknowledgedUnknown: String? = null,
): Confirmation.Typed = Confirmation.Typed(text, ShownWrite(cluster, target, action.kind), acknowledgedUnknown)
