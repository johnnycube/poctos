package io.github.johnnycube.poctos.domain.status

import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.HardwareType
import io.github.johnnycube.poctos.domain.model.LinkState
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals

class HealthTest {
    @Test
    fun aReadyRunningMachineIsHealthy() {
        assertEquals(HealthVerdict(HealthState.HEALTHY), TalosHealth.of(Fixtures.runningStatus()))
    }

    @Test
    fun aRunningMachineWithUnmetConditionsIsAWarningThatSaysWhy() {
        val verdict = TalosHealth.of(Fixtures.notReady("nodeReady" to "kubelet is not healthy"))
        assertEquals(HealthState.WARNING, verdict.state)
        assertEquals("nodeReady: kubelet is not healthy", verdict.reason)
    }

    @Test
    fun stagesOnTheWayAreProgressAndMaintenanceIsSuspended() {
        assertEquals(HealthState.PROGRESSING, TalosHealth.of(MachineStatus(MachineStage.UPGRADING, false, emptyList())).state)
        assertEquals("Shutting down", TalosHealth.of(MachineStatus(MachineStage.SHUTTING_DOWN, false, emptyList())).reason)
        assertEquals(HealthState.SUSPENDED, TalosHealth.of(MachineStatus(MachineStage.MAINTENANCE, false, emptyList())).state)
        assertEquals(HealthState.UNKNOWN, TalosHealth.of(MachineStatus(MachineStage.UNKNOWN, false, emptyList())).state)
    }

    @Test
    fun servicesAreJudgedByTheirCheckFirstAndTheirStateWithoutOne() {
        assertEquals(HealthState.HEALTHY, TalosHealth.of(Fixtures.service("apid")).state)
        val unhealthy = TalosHealth.of(Fixtures.service("kubelet", health = ServiceHealth.UNHEALTHY, message = "connection refused"))
        assertEquals(HealthVerdict(HealthState.FAILED, "connection refused"), unhealthy)
        assertEquals(HealthState.FAILED, TalosHealth.of(Fixtures.service("etcd", "Failed", ServiceHealth.UNKNOWN)).state)
        assertEquals(HealthState.HEALTHY, TalosHealth.of(Fixtures.service("udevd", health = ServiceHealth.UNKNOWN)).state)
        assertEquals(HealthState.SUSPENDED, TalosHealth.of(Fixtures.service("ext", "Finished", ServiceHealth.UNKNOWN)).state)
        assertEquals(HealthState.PROGRESSING, TalosHealth.of(Fixtures.service("etcd", "Waiting", ServiceHealth.UNKNOWN)).state)
        assertEquals(HealthVerdict(HealthState.UNKNOWN, "Odd"), TalosHealth.of(Fixtures.service("x", "Odd", ServiceHealth.UNKNOWN)))
    }

    @Test
    fun unhealthyServicesComeFirst() {
        val services = listOf(
            Fixtures.service("apid"),
            Fixtures.service("kubelet", health = ServiceHealth.UNHEALTHY),
            Fixtures.service("etcd", "Waiting", ServiceHealth.UNKNOWN),
            Fixtures.service("cri"),
        )
        assertEquals(listOf("kubelet", "etcd", "apid", "cri"), TalosHealth.sorted(services).map { it.id })
    }

    @Test
    fun etcdAlarmsAreWarnings() {
        assertEquals(HealthVerdict(HealthState.WARNING, "NOSPACE"), TalosHealth.of(Fixtures.etcdStatus(1u, 1u, listOf("NOSPACE"))))
        assertEquals(HealthState.HEALTHY, TalosHealth.of(Fixtures.etcdStatus(1u, 2u)).state)
    }

    @Test
    fun aPhysicalLinkThatIsDownIsAWarningAndOneThatIsUpIsHealthy() {
        val link = Fixtures.links().first { it.id == "eth0" }
        assertEquals(HealthState.HEALTHY, TalosHealth.of(link, addressed = true))
        assertEquals(HealthState.WARNING, TalosHealth.of(link.copy(state = LinkState.DOWN), addressed = false))
        assertEquals(HealthState.WARNING, TalosHealth.of(link.copy(state = LinkState.LOWER_LAYER_DOWN), addressed = false))
        assertEquals(HealthState.WARNING, TalosHealth.of(link.copy(state = LinkState.NOT_PRESENT, hardwareType = 32), addressed = false))
        assertEquals(HealthState.UNKNOWN, TalosHealth.of(link.copy(state = LinkState.UNKNOWN), addressed = true))
        assertEquals(HealthState.SUSPENDED, TalosHealth.of(link.copy(state = LinkState.DORMANT), addressed = true))
        assertEquals(HealthState.PROGRESSING, TalosHealth.of(link.copy(state = LinkState.TESTING), addressed = true))
    }

    /** Q3: tunnels that stay down on every node are not a warning; a virtual link that carries an address is. */
    @Test
    fun aVirtualLinkThatIsDownIsAWarningOnlyWithAnAddress() {
        val links = Fixtures.links().associateBy { it.id }
        assertEquals(HealthState.SUSPENDED, TalosHealth.of(links.getValue("tunl0"), addressed = false))
        assertEquals(HealthState.SUSPENDED, TalosHealth.of(links.getValue("sit0"), addressed = false))
        val bridge = links.getValue("cni0").copy(state = LinkState.DOWN)
        assertEquals(HealthState.SUSPENDED, TalosHealth.of(bridge, addressed = false))
        assertEquals(HealthState.WARNING, TalosHealth.of(bridge, addressed = true))
    }

    @Test
    fun theHardwareTypesTalosShowsHaveNames() {
        assertEquals(HardwareType.ETHERNET, HardwareType.of(1))
        assertEquals(HardwareType.LOOPBACK, HardwareType.of(772))
        assertEquals(HardwareType.NONE, HardwareType.of(65534))
        assertEquals(HardwareType.SIT_TUNNEL, HardwareType.of(776))
        assertEquals(HardwareType.OTHER, HardwareType.of(280))
    }

    @Test
    fun anEtcdMemberWithNoLeaderAtTheMomentIsUnknown() {
        assertEquals(HealthState.UNKNOWN, TalosHealth.of(Fixtures.etcdStatus(1UL, 0UL)).state)
        // As a real etcd reports it: its "no leader" error is the missing leader, not an alarm (review G1).
        assertEquals(HealthVerdict(HealthState.UNKNOWN), TalosHealth.of(Fixtures.etcdNoLeader(1UL)))
        val alarm = TalosHealth.of(Fixtures.etcdStatus(1UL, 0UL, listOf(EtcdMemberStatus.NO_LEADER_ERROR, "NOSPACE")))
        assertEquals(HealthVerdict(HealthState.WARNING, "NOSPACE"), alarm)
        assertEquals(HealthState.HEALTHY, TalosHealth.of(Fixtures.etcdStatus(1UL, 2UL)).state)
    }
}
