package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.usecase.bridge.CheckPock8s
import io.github.johnnycube.poctos.domain.usecase.bridge.OpenInPock8s
import io.github.johnnycube.poctos.domain.usecase.cluster.LoadCertificateNotices
import io.github.johnnycube.poctos.domain.usecase.cluster.LoadUnusableEntries
import io.github.johnnycube.poctos.domain.usecase.cluster.RequestLocalNetworkAccess
import io.github.johnnycube.poctos.domain.usecase.list.LoadListSort
import io.github.johnnycube.poctos.domain.usecase.list.SaveListSort
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.machine.FindKubernetesApi
import io.github.johnnycube.poctos.domain.usecase.machine.LoadDisks
import io.github.johnnycube.poctos.domain.usecase.machine.LoadEtcdMembers
import io.github.johnnycube.poctos.domain.usecase.machine.LoadEtcdStatus
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachine
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachineStatus
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMembers
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMounts
import io.github.johnnycube.poctos.domain.usecase.machine.LoadNetwork
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads

/**
 * The use cases behind the member list, the machine screen and a machine's areas. One holder, so the composition root
 * passes them at once.
 */
class MachineUseCases(
    val loadMembers: LoadMembers,
    val loadMachineStatus: LoadMachineStatus,
    val loadMachine: LoadMachine,
    val observeReloads: ObserveReloads,
    val requestLocalNetworkAccess: RequestLocalNetworkAccess,
    val whileUnlocked: WhileUnlocked,
    val loadEtcdStatus: LoadEtcdStatus,
    val loadEtcdMembers: LoadEtcdMembers,
    val loadCertificateNotices: LoadCertificateNotices,
    val loadUnusableEntries: LoadUnusableEntries,
    val loadDisks: LoadDisks,
    val loadNetwork: LoadNetwork,
    val loadMounts: LoadMounts,
    /** The member list's order across restarts. */
    val loadListSort: LoadListSort,
    val saveListSort: SaveListSort,
    /** The way to the same cluster in pock8s. */
    val findKubernetesApi: FindKubernetesApi,
    val checkPock8s: CheckPock8s,
    val openInPock8s: OpenInPock8s,
)
