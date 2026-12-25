package io.github.johnnycube.poctos.domain.usecase.cluster

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.DemoCluster
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.time.Clock

/**
 * Adds the demo cluster (spec, "The demo cluster"), only ever because the user asked for it. It saves the one row and nothing
 * else: it is no import, and there is no vault entry to write, since the demo has no key. A demo that is there already stays as
 * it is. A row that could not be saved is a failure without the cause's text, as in `ClusterStore`.
 */
@Inject
class AddDemoCluster(private val clusters: ClusterRepository, private val demo: DemoCluster, private val clock: Clock) {
    // detekt: ensureActive() throws the caller's cancellation again, before anything else.
    @Suppress("SuspendFunSwallowedCancellation")
    suspend operator fun invoke(): Outcome<ClusterId> = try {
        if (clusters.find(ClusterId.DEMO) == null) clusters.save(demo.addedAt(clock.now()))
        Outcome.Success(ClusterId.DEMO)
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        Outcome.Failure(TalosFailure.Unexpected("the demo cluster could not be stored"))
    }
}
