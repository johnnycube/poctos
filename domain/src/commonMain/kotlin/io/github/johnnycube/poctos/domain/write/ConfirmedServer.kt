package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.TalosCluster

/**
 * Where a ticket's write may go (M4-5 step A2, design question Q13): the confirmed cluster's endpoints and the
 * fingerprint of its CA, the one trust anchor of its connections, as the window read them from its own repository when
 * it minted the ticket. The write channel compares the endpoints and CA the gateway reports for the client it is about to
 * send on with them ([admits]). In step A2 that report is the gateway's word, not the client's; step A3 binds the check
 * to the library's `OutgoingWrite`.
 *
 * Endpoints are compared structurally, never as strings, read as talos-kmp's `TalosEndpoint.parse` reads them
 * ([normalised]): the host lower-cased, an IPv6 host with or without brackets, and the port made explicit (50000, apid's,
 * when absent). An endpoint that does not read that way admits nothing. Only the cluster is bound, not the identity
 * (Q97: one identity per registration).
 */
@ConsistentCopyVisibility
data class ConfirmedServer private constructor(
    /** The normalised endpoints, or null when one of the stored ones does not read as an endpoint: then nothing is admitted. */
    val endpoints: Set<String>?,
    val caFingerprint: CaFingerprint?,
) {
    /**
     * Whether a client that tries [endpoints] in order and trusts only the CA of [caFingerprint] reaches the confirmed
     * cluster: the same CA, and every endpoint it may try among the confirmed ones.
     */
    fun admits(endpoints: List<String>, caFingerprint: CaFingerprint): Boolean {
        val confirmed = this.endpoints ?: return false
        if (endpoints.isEmpty() || caFingerprint.sha256Hex.lowercase() != this.caFingerprint?.sha256Hex?.lowercase()) return false
        return endpoints.all { normalised(it)?.let(confirmed::contains) == true }
    }

    override fun toString(): String = "ConfirmedServer(${endpoints?.joinToString() ?: "none"})"

    internal companion object {
        /** What a client of [cluster] is compared with. */
        fun of(cluster: TalosCluster): ConfirmedServer {
            val endpoints = cluster.endpoints.map(::normalised)
            return ConfirmedServer(endpoints.takeIf { it.isNotEmpty() && null !in it }?.filterNotNull()?.toSet(), cluster.caFingerprint)
        }

        /** For a ticket whose cluster the window does not know (a test's forged ticket): admits nothing. */
        val NOWHERE: ConfirmedServer = ConfirmedServer(null, null)

        private const val APID_PORT = 50000
        private const val MAX_PORT = 65535

        /**
         * `host:port` with a lower-case host and an explicit port, an IPv6 host in brackets; null when [endpoint] is none.
         * It reads an endpoint exactly as talos-kmp's `TalosEndpoint.parse`, which the gateway connects with and the
         * import checks with (A2 review M1): a leading `https://` and trailing slashes go, `[v6]` and `[v6]:port` keep
         * their brackets apart, one colon is `host:port`, more than one a bare IPv6 address on apid's port, and the host
         * has no whitespace and none of `/?#@`. Only the host's case is folded on top, as a host name's case means nothing.
         */
        fun normalised(endpoint: String): String? {
            val value = endpoint.trim().removePrefix("https://").trimEnd('/')
            if (value.isEmpty()) return null
            val (host, port) = if (value.startsWith("[")) {
                val close = value.indexOf(']')
                if (close <= 1) return null
                val rest = value.substring(close + 1)
                value.substring(1, close) to (if (rest.isEmpty()) APID_PORT else rest.removePrefix(":").toIntOrNull() ?: return null)
            } else {
                when (value.count { it == ':' }) {
                    0 -> value to APID_PORT
                    1 -> value.substringBefore(':') to (value.substringAfter(':').toIntOrNull() ?: return null)
                    // A bare IPv6 address, on apid's port.
                    else -> value to APID_PORT
                }
            }
            if (host.isEmpty() || host.any { it.isWhitespace() || it in "/?#@" } || port !in 1..MAX_PORT) return null
            val folded = host.lowercase()
            return if (':' in folded) "[$folded]:$port" else "$folded:$port"
        }
    }
}
