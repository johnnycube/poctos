package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.TalosCluster

/**
 * Where a ticket's write may go (M4-5 step A2, design question Q13): the confirmed cluster's endpoints and the
 * fingerprint of its CA, the one trust anchor of its connections, as the window read them from its own repository when
 * it minted the ticket. The write channel compares the client it is about to send on with them ([admits]), so a write
 * goes only to the cluster the user confirmed, whatever cluster id and client the gateway wired.
 *
 * Endpoints are compared structurally, never as strings: `host` or `host:port`, the host lower-cased, an IPv6 host with
 * or without brackets, and the port made explicit (50000, apid's, when absent). An endpoint that does not read that way
 * admits nothing. Only the cluster is bound, not the identity (Q97: one identity per registration).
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

        /** `host:port` with a lower-case host and an explicit port, an IPv6 host in brackets; null when [endpoint] is none. */
        fun normalised(endpoint: String): String? {
            val text = endpoint.trim().lowercase()
            if (text.isEmpty() || text.any { it.isWhitespace() || it == '/' || it == '@' }) return null
            val (host, port) = when {
                text.startsWith("[") -> {
                    val close = text.indexOf(']')
                    if (close < 0) return null
                    val rest = text.substring(close + 1)
                    text.substring(1, close) to when {
                        rest.isEmpty() -> APID_PORT
                        rest.startsWith(":") -> rest.substring(1).toIntOrNull() ?: return null
                        else -> return null
                    }
                }
                // More than one colon and no brackets: an IPv6 address without a port.
                text.count { it == ':' } > 1 -> text to APID_PORT
                ':' in text -> text.substringBefore(':') to (text.substringAfter(':').toIntOrNull() ?: return null)
                else -> text to APID_PORT
            }
            if (host.isEmpty() || port !in 1..MAX_PORT) return null
            return if (':' in host) "[$host]:$port" else "$host:$port"
        }
    }
}
