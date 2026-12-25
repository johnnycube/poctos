package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.usecase.cluster.AddDemoCluster
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster
import io.github.johnnycube.poctos.domain.usecase.write.FollowStep
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Nothing the demo does opens a socket or looks up a name, in a process where both are written down and refused. The first test
 * is the control: the trap does catch what an app would do to reach a machine. A channel of `java.nio` does not pass through
 * these factories; DemoSourcesTest keeps the module from naming any class of `java`.
 */
class DemoOpensNoSocketTest {
    @BeforeTest
    fun trap() {
        NetworkTrap.set()
        NetworkTrap.touched.clear()
    }

    @Test
    fun theTrapCatchesWhatWouldReachAMachine() {
        assertFails { Socket("192.0.2.11", 50_000).close() }
        assertFails { Socket("cp-1.demo.invalid", 50_000).close() }
        assertFails { InetAddress.getByName("cp-2.demo.invalid") }
        assertFails { DatagramSocket().close() }
        assertFails { ServerSocket(0).close() }
        assertEquals(
            setOf("socket", "lookup of cp-1.demo.invalid", "lookup of cp-2.demo.invalid", "datagram socket", "server socket"),
            NetworkTrap.touched.toSet(),
        )
    }

    /** All that a visit to the demo can do: add, every read of every machine, logs, both writes and their follow, remove. */
    @Test
    fun aWholeVisitToTheDemoTouchesNoNetwork() = runTest {
        val kit = DemoKit(this)
        kit.network.permission = LocalNetworkPermission.DENIED
        kit.clusters.remove(ClusterId.DEMO)
        AddDemoCluster(kit.clusters, DemoClusterRow(), kit.clock)().value()
        val session = kit.session()
        for (node in DemoMachine.entries.map { it.address } + null) {
            listOf(
                session.members(node), session.version(node), session.identity(node), session.machineStatus(node), session.services(node),
                session.memory(node), session.loadAverage(node), session.etcdMembers(node), session.etcdStatus(node), session.disks(node),
                session.networkLinks(node), session.networkAddresses(node), session.mounts(node), session.kubernetesEndpoint(node),
                session.apiServerPort(node, "demo-cp-1"),
            )
            session.log(node, LogSource.Kernel, 10).take(50).toList()
            session.log(node, LogSource.Service("kubelet"), 10).take(12).toList()
        }
        kit.openWindow()
        assertIs<WriteResult.Accepted>(kit.confirmed(DemoMachine.CP_1, MachineAction.Reboot))
        val start = kit.follow.start(ClusterId.DEMO, DemoMachine.CP_1.address, MachineActionKind.REBOOT)
        assertEquals(FollowStep.BACK, kit.follow(ClusterId.DEMO, DemoMachine.CP_1.address, start).toList().last().step)
        kit.openWindow()
        assertIs<WriteResult.Accepted>(kit.confirmed(DemoMachine.WORKER_1, MachineAction.Shutdown))
        RemoveCluster(kit.clusters, kit.vault, kit.sessions, kit.authority.window)(ClusterId.DEMO)
        assertTrue(kit.clusters.all.isEmpty())
        assertEquals(emptyList(), NetworkTrap.touched)
    }
}
