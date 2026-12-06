package io.github.johnnycube.poctos.domain.usecase.cluster

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.HostLocality
import io.github.johnnycube.poctos.domain.model.LocalNetworkAddresses
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.LocalNetworkAccess

/**
 * Whether the app may connect to [host] now, asked before the first byte goes out by the session gate. A blocked TCP
 * connection on Android 17 does not fail fast, it times out (the platform's documentation), so finding out by
 * connecting would cost the user the whole connect timeout and still say "timeout". Talos endpoints are usually on the
 * LAN, so this matters for most users.
 *
 * Loopback is never gated. With the permission granted or on a platform without the gate this is one cheap read. Every
 * other host goes to the platform ([LocalNetworkAccess.isOnLocalNetwork]): it applies [LocalNetworkAddresses] to
 * literals and to the addresses a name resolves to, and it knows what the text cannot: a LAN address that a VPN carries
 * is not local network.
 */
@Inject
class CheckLocalNetwork(private val access: LocalNetworkAccess) {
    /** Null when the connection may go ahead, else the failure that asks for access. */
    suspend operator fun invoke(host: String): TalosFailure.LocalNetworkDenied? {
        val permission = access.permission()
        if (!permission.blocksLocalNetwork) return null
        if (LocalNetworkAddresses.classify(host) == HostLocality.LOOPBACK) return null
        return if (access.isOnLocalNetwork(host)) TalosFailure.LocalNetworkDenied(host, permission) else null
    }
}
