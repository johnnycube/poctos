package io.github.johnnycube.poctos.domain.testing

import io.github.johnnycube.poctos.domain.model.HostLocality
import io.github.johnnycube.poctos.domain.model.LocalNetworkAddresses
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.port.LocalNetworkAccess

/**
 * The platform's local network gate, scripted. [permission] is what the platform reports now; [onRequest] and
 * [onSettings] are what it reports after the system dialog or the settings screen (the user's answer). [localNames]
 * are names the platform resolves to the local network; literals and `.local` names follow [LocalNetworkAddresses], unless
 * they are in [viaVpn], the hosts a VPN carries. Every lookup is recorded.
 */
class FakeLocalNetworkAccess(
    var permission: LocalNetworkPermission = LocalNetworkPermission.NOT_REQUIRED,
    var onRequest: LocalNetworkPermission = LocalNetworkPermission.GRANTED,
    var onSettings: LocalNetworkPermission = LocalNetworkPermission.GRANTED,
    val localNames: MutableSet<String> = mutableSetOf(),
    val viaVpn: MutableSet<String> = mutableSetOf(),
) : LocalNetworkAccess {
    var requests: Int = 0
        private set
    var settingsOpened: Int = 0
        private set
    val lookups: MutableList<String> = mutableListOf()

    override fun permission(): LocalNetworkPermission = permission

    override suspend fun isOnLocalNetwork(host: String): Boolean {
        lookups += host
        if (host in viaVpn) return false
        return host in localNames || LocalNetworkAddresses.classify(host) == HostLocality.LOCAL
    }

    override suspend fun request(): LocalNetworkPermission {
        requests++
        permission = onRequest
        return permission
    }

    override suspend fun openSettings(): LocalNetworkPermission {
        settingsOpened++
        permission = onSettings
        return permission
    }
}
