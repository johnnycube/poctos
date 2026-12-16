package io.github.johnnycube.poctos.domain.usecase.write

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.SameCluster
import io.github.johnnycube.poctos.domain.model.SameMachine
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ActionLog
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.WriteHold
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * The last write sent to a machine, through any registration of its cluster, from the action log, or an earlier one whose
 * outcome is still unknown: a started row alone, after the app stopped, reads as unknown. A confirmed write that was
 * not sent does not count, so it cannot hide an earlier unknown outcome. The machine is the same one as for the send,
 * which asks for the acknowledgement of an unknown outcome.
 */
@Inject
class ObserveLastWrite(private val clusters: ClusterRepository, private val log: ActionLog) {
    operator fun invoke(cluster: ClusterId, shown: WriteTarget): Flow<LastWrite?> =
        clusters.onMachine(cluster, shown) { machine -> log.observeSent(machine).map(LastWrite::ofMachine) }
}

/**
 * The write that holds a machine, whichever screen, registration or run of the app sent it ([MachineHolds]), for the
 * screen to show. `SendMachineWrite` asks for itself.
 */
@Inject
class ObserveWriteHold(private val clusters: ClusterRepository, private val holds: MachineHolds) {
    operator fun invoke(cluster: ClusterId, shown: WriteTarget): Flow<WriteHold?> = clusters.onMachine(cluster, shown, holds::observe)
}

/** [read] of the machine [shown] in [cluster], again when the registrations change; null while the cluster is not stored. */
@OptIn(ExperimentalCoroutinesApi::class)
private fun <T> ClusterRepository.onMachine(cluster: ClusterId, shown: WriteTarget, read: (SameMachine) -> Flow<T?>): Flow<T?> =
    observeAll()
        .map { all -> all.firstOrNull { it.id == cluster }?.let { SameCluster.of(it, all).machine(shown) } }
        .distinctUntilChanged()
        .flatMapLatest { machine -> machine?.let(read) ?: flowOf(null) }
        .distinctUntilChanged()
