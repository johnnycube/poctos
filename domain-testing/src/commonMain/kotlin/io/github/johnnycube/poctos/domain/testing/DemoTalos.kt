package io.github.johnnycube.poctos.domain.testing

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.UnmetCondition
import io.github.johnnycube.poctos.domain.usecase.write.CheckUpgradeImage

/**
 * The demo clusters of debug builds and the content of screenshot tests: a healthy-looking homelab with three control
 * plane nodes and two workers, one of them in trouble; an edge cluster with an admin certificate whose second node is
 * upgrading, already on the new release, so the two run different versions; and a cluster that never answers.
 * Endpoints are under `.invalid`, which never resolves (RFC 6761), so nothing can reach a real machine by accident.
 */
object DemoTalos {
    val homelab: TalosCluster = Fixtures.cluster(
        id = "demo-homelab",
        name = "homelab",
        endpoints = listOf("cp-1.homelab.invalid", "cp-2.homelab.invalid"),
        nodes = listOf("10.20.0.11"),
        roles = Fixtures.roles(TalosRole.READER),
    )

    val edge: TalosCluster = Fixtures.cluster(
        id = "demo-edge",
        name = "edge-admin",
        endpoints = listOf("edge.invalid:50000"),
        nodes = listOf("10.30.0.5"),
        roles = Fixtures.roles(TalosRole.ADMIN),
    )

    val offline: TalosCluster = Fixtures.cluster(
        id = "demo-offline",
        name = "basement",
        endpoints = listOf("nas.basement.invalid"),
        nodes = emptyList(),
        roles = Fixtures.roles(TalosRole.OPERATOR),
    )

    val clusters: List<TalosCluster> = listOf(homelab, edge, offline)

    /** Fills a session of a demo cluster with its machines; unknown clusters stay empty. */
    fun script(cluster: ClusterId, session: FakeClusterSession) {
        when (cluster) {
            homelab.id -> homelabMachines().forEach { session.machines[it.member.node] = it }
            edge.id -> {
                edgeMachines().forEach { session.machines[it.member.node] = it }
                session.writes.onAccepted = { write -> playOut(session, write) }
            }
            offline.id -> TalosCall.entries.forEach { session.failures[it] = TalosFailure.Unreachable("connection refused") }
        }
    }

    /**
     * What a machine of the demo does after it accepted a write, one answer per status poll: it leaves, is out of reach
     * for a while, boots and is back; a shutdown machine stays out of reach. An upgraded machine comes back on the
     * image's release, so the progress can say it matches.
     */
    fun playOut(session: FakeClusterSession, write: MachineWrite) {
        val leaving = when (write.action) {
            MachineAction.Reboot -> MachineStage.REBOOTING
            MachineAction.Shutdown -> MachineStage.SHUTTING_DOWN
            is MachineAction.Upgrade -> MachineStage.UPGRADING
        }
        val away = Outcome.Failure(TalosFailure.Unreachable("connection refused"))
        val steps = buildList<Outcome<MachineStatus>> {
            repeat(2) { add(Outcome.Success(MachineStatus(leaving, ready = false, unmetConditions = emptyList()))) }
            repeat(if (write.action == MachineAction.Shutdown) 1 else 3) { add(away) }
            if (write.action != MachineAction.Shutdown) {
                repeat(2) { add(Outcome.Success(MachineStatus(MachineStage.BOOTING, ready = false, unmetConditions = emptyList()))) }
                add(Outcome.Success(Fixtures.runningStatus()))
            }
        }
        session.statusScript[write.node] = ArrayDeque(steps)
        val upgrade = write.action as? MachineAction.Upgrade ?: return
        val release = CheckUpgradeImage.releaseOf(upgrade.image) ?: return
        session.machines[write.node]?.let { machine -> session.machines[write.node] = machine.copy(version = machine.version.copy(tag = release)) }
    }

    fun homelabMachines(): List<FakeMachine> {
        val cps = listOf("talos-cp-1" to "10.20.0.11", "talos-cp-2" to "10.20.0.12", "talos-cp-3" to "10.20.0.13")
        val etcdMembers = cps.mapIndexed { index, (host, address) ->
            Fixtures.etcdMember((0x1a2b3c00u + index.toUInt()).toULong(), host, address)
        }
        val controlPlanes = cps.mapIndexed { index, (host, address) ->
            FakeMachine(
                member = Fixtures.member(host, address, if (index == 0) MachineType.INIT else MachineType.CONTROL_PLANE),
                services = Fixtures.controlPlaneServices(),
                memory = Fixtures.memory(totalGib = 4.0, availableGib = 1.6 + index * 0.3),
                load = Fixtures.load(0.61 - index * 0.1, 0.55, 0.48),
                etcdMembers = etcdMembers,
                etcdStatus = Fixtures.etcdStatus(etcdMembers[index].id, etcdMembers[0].id),
            )
        }
        val workers = listOf(
            FakeMachine(
                member = Fixtures.member("talos-worker-1", "10.20.0.21"),
                memory = Fixtures.memory(totalGib = 16.0, availableGib = 9.2),
                load = Fixtures.load(1.12, 0.96, 0.88),
            ),
            FakeMachine(
                member = Fixtures.member("talos-worker-2", "10.20.0.22"),
                status = MachineStatus(
                    MachineStage.RUNNING,
                    ready = false,
                    unmetConditions = listOf(UnmetCondition("nodeReady", "kubelet is not healthy")),
                ),
                services = Fixtures.services().map {
                    if (it.id == "kubelet") {
                        Fixtures.service(
                            "kubelet",
                            "Running",
                            ServiceHealth.UNHEALTHY,
                            "Get \"http://127.0.0.1:10248/healthz\": connection refused",
                        )
                    } else {
                        it
                    }
                },
                memory = Fixtures.memory(totalGib = 16.0, availableGib = 1.1),
                load = Fixtures.load(3.85, 3.4, 2.9),
            ),
        )
        return controlPlanes + workers
    }

    fun edgeMachines(): List<FakeMachine> {
        val etcd = listOf(Fixtures.etcdMember(0x51u, "edge-cp", "10.30.0.5"))
        return listOf(
            FakeMachine(
                member = Fixtures.member("edge-cp", "10.30.0.5", MachineType.INIT, version = "v1.14.6"),
                version = Fixtures.version("v1.14.6"),
                services = Fixtures.controlPlaneServices(),
                memory = Fixtures.memory(totalGib = 2.0, availableGib = 0.7),
                etcdMembers = etcd,
                etcdStatus = Fixtures.etcdStatus(0x51u, 0x51u, errors = listOf("NOSPACE")),
            ),
            FakeMachine(
                member = Fixtures.member("edge-worker", "10.30.0.6", version = "v1.14.7"),
                version = Fixtures.version("v1.14.7"),
                status = MachineStatus(MachineStage.UPGRADING, ready = false, unmetConditions = emptyList()),
                failures = mapOf(TalosCall.SERVICES to TalosFailure.Unreachable("node is rebooting")),
            ),
        )
    }
}
