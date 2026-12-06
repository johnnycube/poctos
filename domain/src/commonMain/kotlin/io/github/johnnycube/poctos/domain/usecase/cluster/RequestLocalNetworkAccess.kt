package io.github.johnnycube.poctos.domain.usecase.cluster

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.LocalNetworkAccess

/**
 * The "Grant access" action of a `LocalNetworkDenied` failure. The failure's text has already said why the app asks, so
 * this goes straight to the system dialog; once Android no longer shows it ("don't ask again"), to the app's settings
 * instead, the only place left where the user can allow it. Afterwards every screen loads again by itself. Returns the
 * permission afterwards.
 */
@Inject
class RequestLocalNetworkAccess(private val access: LocalNetworkAccess, private val sessions: ClusterSessions) {
    suspend operator fun invoke(): LocalNetworkPermission {
        val after = when (val now = access.permission()) {
            LocalNetworkPermission.NOT_ASKED, LocalNetworkPermission.DENIED -> access.request()
            LocalNetworkPermission.DENIED_PERMANENTLY -> access.openSettings()
            LocalNetworkPermission.GRANTED, LocalNetworkPermission.NOT_REQUIRED -> now
        }
        sessions.renew()
        return after
    }
}
