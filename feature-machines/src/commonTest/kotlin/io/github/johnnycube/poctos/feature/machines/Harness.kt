package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.usecase.cluster.RequestLocalNetworkAccess
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.machine.LoadDisks
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachine
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachineStatus
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMembers
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMounts
import io.github.johnnycube.poctos.domain.usecase.machine.LoadNetwork
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads

/** The demo clusters behind real use cases, with every fake reachable for scripting and checks. */
class Harness {
    val clusters = FakeClusterRepository(DemoTalos.clusters)
    /** Every session, also one opened again after a lock, answers as the demo clusters do. */
    val sessions = FakeClusterSessions(script = DemoTalos::script)
    val network = FakeLocalNetworkAccess()
    val useCases = MachineUseCases(
        LoadMembers(sessions, clusters),
        LoadMachineStatus(sessions),
        LoadMachine(sessions),
        ObserveReloads(sessions),
        RequestLocalNetworkAccess(network, sessions),
        WhileUnlocked(sessions),
        LoadDisks(sessions),
        LoadNetwork(sessions),
        LoadMounts(sessions),
    )

    val homelab get() = sessions.session(DemoTalos.homelab.id)
}
