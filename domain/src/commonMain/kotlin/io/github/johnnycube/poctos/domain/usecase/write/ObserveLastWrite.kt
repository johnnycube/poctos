package io.github.johnnycube.poctos.domain.usecase.write

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.port.ActionLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The last write sent to a machine, from the action log: a started row alone, after the app stopped, reads as unknown. A
 * confirmed write that was not sent does not count, so it cannot hide an earlier unknown outcome.
 */
@Inject
class ObserveLastWrite(private val log: ActionLog) {
    operator fun invoke(cluster: ClusterId, node: String): Flow<LastWrite?> =
        log.observeLatestSent(cluster, node).map(LastWrite::of).distinctUntilChanged()
}
