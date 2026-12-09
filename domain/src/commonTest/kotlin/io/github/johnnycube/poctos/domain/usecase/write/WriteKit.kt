package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlin.time.TimeSource

/** The pieces of the write use cases: an admin cluster `lab` with the demo homelab's machines, and its window. */
class WriteKit(roles: TalosRole = TalosRole.ADMIN, timeSource: TimeSource.WithComparableMarks? = null) {
    val time = TestTime()
    val cluster = Fixtures.cluster(id = "lab", name = "homelab", roles = Fixtures.roles(roles))
    val clusters = FakeClusterRepository(listOf(cluster))
    val sessions = FakeClusterSessions { _, session -> DemoTalos.homelabMachines().forEach { session.machines[it.member.node] = it } }
    val session get() = sessions.session(cluster.id)
    val window = WriteWindow(timeSource ?: time)
    val log = FakeActionLog()
    val seen = SeenLeaving()
    val reauth = FakeReauth()
    val ids = SequentialIds("attempt-")

    fun openWindow() {
        checkNotNull(window.open(cluster.id, window.lockEpoch))
    }

    companion object {
        val worker = WriteTarget("10.20.0.21", "talos-worker-1", controlPlane = false)
        val controlPlane = WriteTarget("10.20.0.11", "talos-cp-1", controlPlane = true)
    }
}
