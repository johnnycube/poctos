package io.github.johnnycube.poctos.domain.status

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
}
