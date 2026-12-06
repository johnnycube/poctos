package io.github.johnnycube.poctos.domain.port

import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission

/**
 * The platform's gate on the local network (Android 17, `ACCESS_LOCAL_NETWORK`). A port because only the app can read a
 * runtime permission and show the system dialog; the decision when to ask lives in the domain (`CheckLocalNetwork`,
 * `RequestLocalNetworkAccess`). Platforms without such a gate use [NotRequired].
 */
interface LocalNetworkAccess {
    /** The permission now. Cheap; read before every connection, because the user can change it in settings at any time. */
    fun permission(): LocalNetworkPermission

    /**
     * Whether the app reaches [host] over the local network, which Android gates: a literal or a resolved address in the
     * ranges of `LocalNetworkAddresses`, or a `.local` name, unless a VPN carries it. False when a name does not resolve.
     * Resolving is allowed without the permission (DNS to the configured server is exempt); a `.local` name is never
     * resolved, because mDNS itself needs the permission. Asked only while the permission blocks, never for loopback.
     */
    suspend fun isOnLocalNetwork(host: String): Boolean

    /** Shows the system dialog and returns the permission once the user answered it. */
    suspend fun request(): LocalNetworkPermission

    /** Opens the app's system settings and returns the permission once the user comes back. */
    suspend fun openSettings(): LocalNetworkPermission

    /** No gate: every host may be reached. */
    object NotRequired : LocalNetworkAccess {
        override fun permission(): LocalNetworkPermission = LocalNetworkPermission.NOT_REQUIRED

        override suspend fun isOnLocalNetwork(host: String): Boolean = false

        override suspend fun request(): LocalNetworkPermission = LocalNetworkPermission.NOT_REQUIRED

        override suspend fun openSettings(): LocalNetworkPermission = LocalNetworkPermission.NOT_REQUIRED
    }
}
