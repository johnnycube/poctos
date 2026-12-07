package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.usecase.cluster.RequestLocalNetworkAccess
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachine
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachineStatus
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMembers
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads

/** The use cases behind the member list and the machine screen. One holder, so the composition root passes them at once. */
class MachineUseCases(
    val loadMembers: LoadMembers,
    val loadMachineStatus: LoadMachineStatus,
    val loadMachine: LoadMachine,
    val observeReloads: ObserveReloads,
    val requestLocalNetworkAccess: RequestLocalNetworkAccess,
    val whileUnlocked: WhileUnlocked,
)
