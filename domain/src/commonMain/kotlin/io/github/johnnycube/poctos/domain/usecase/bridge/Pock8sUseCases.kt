package io.github.johnnycube.poctos.domain.usecase.bridge

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.Pock8sState
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.Pock8sApp

/** What the pock8s on this device can do. */
@Inject
class CheckPock8s(private val app: Pock8sApp) {
    suspend operator fun invoke(): Pock8sState = app.state()
}

/**
 * Opens pock8s at [KubernetesServer], or just opens it. Only while poctos is unlocked: a lock before the send stops it, so a
 * tap that raced the lock tells no other app anything. Null then, else what was found on the device.
 */
@Inject
class OpenInPock8s(private val app: Pock8sApp, private val sessions: ClusterSessions) {
    suspend operator fun invoke(server: KubernetesServer?): Pock8sState? {
        var found: Pock8sState? = null
        sessions.whileUnlocked { found = app.open(server) }
        return found
    }
}
