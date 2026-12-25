package io.github.johnnycube.poctos.domain.port

import io.github.johnnycube.poctos.domain.model.TalosCluster
import kotlin.time.Instant

/**
 * The demo cluster as it is stored: made up, under the fixed id `ClusterId.DEMO`, without a key and with endpoints that never
 * resolve. `data-demo` has it, together with the sessions that answer for it.
 */
fun interface DemoCluster {
    fun addedAt(now: Instant): TalosCluster
}
