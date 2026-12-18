package io.github.johnnycube.poctos.domain.usecase.cluster

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.port.LocalDatabase
import kotlinx.coroutines.flow.StateFlow

/** Whether the cluster list was lost with its key and the user still has to be told. */
@Inject
class ObserveClusterListLoss(private val database: LocalDatabase) {
    operator fun invoke(): StateFlow<Boolean> = database.listLost
}

/** The user read that the cluster list was lost; it is not said again. */
@Inject
class AcknowledgeClusterListLoss(private val database: LocalDatabase) {
    suspend operator fun invoke() = database.acknowledgeLoss()
}
