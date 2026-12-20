package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.EndpointAddress
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.session.DefaultClusterSessions

/**
 * Where a ticket's write may go: the confirmed cluster's endpoints and the CA its client must
 * trust, as the window read them from its own repository when it minted the ticket. The write channel's check compares the endpoint of every attempt
 * talos-kmp is about to send (`OutgoingWrite.endpoint`, from the client's own transports) with them ([admits]), so a
 * client built for another cluster sends nothing, whatever cluster id the gateway wired it to.
 *
 * Endpoints are compared structurally, never as strings, read as talos-kmp's `TalosEndpoint.parse` reads them
 * ([normalised], [EndpointAddress]): the host lower-cased, an IPv6 host with or without brackets, and the port made
 * explicit (50000, apid's, when absent; 443 for a URL that names none). An endpoint that does not read that way admits
 * nothing, and the client never dials it; the others of its cluster stay. The domain keeps this reading of its own: it has no library, and the strictest friction of a server
 * ([sameServer]) is decided here; the write channel's tests hold it to the library's parser.
 *
 * The CA is bound too ([caPem]): talos-kmp names the trust of every attempt (`OutgoingWrite.trust`, the SHA-256 of each
 * certificate of the client's CA, from its own TLS setup), and the write channel compares it with the digests of this PEM,
 * every certificate in order. The domain has no SHA-256 of its own, so the channel computes them. A client of the
 * confirmed endpoints that trusts another CA, or one more certificate, sends nothing.
 */
@ConsistentCopyVisibility
data class ConfirmedServer private constructor(
    /** The normalised usable endpoints ([TalosCluster.usableEndpoints]), or null when there is none: then nothing is admitted. */
    val endpoints: Set<String>?,
    /** The confirmed cluster's stored CA PEM, every certificate the client must trust and nothing more; null admits no trust. */
    val caPem: String?,
) {
    /** Whether an attempt dialled at [endpoint] (`host:port`, as talos-kmp names it) goes to the confirmed cluster. */
    fun admits(endpoint: String): Boolean {
        val confirmed = endpoints ?: return false
        return normalised(endpoint)?.let(confirmed::contains) == true
    }

    override fun toString(): String = "ConfirmedServer(${endpoints?.joinToString() ?: "none"}${if (caPem == null) ", no CA" else ""})"

    internal companion object {
        /** What a client of [cluster] is compared with. */
        fun of(cluster: TalosCluster): ConfirmedServer {
            val endpoints = cluster.usableEndpoints.mapNotNull(::normalised).toSet()
            return ConfirmedServer(endpoints.ifEmpty { null }, cluster.caPem)
        }

        /**
         * Whether [a] and [b] are registrations of the same server: they share the CA, the one trust anchor of a Talos
         * cluster (an imported context of the same cluster carries the same CA, as `EtcdRisk` counts them), or an
         * endpoint's host ([hostOf]), whatever the port. Both, so neither another CA on the same address nor another
         * address with the same CA is a weaker way in. The port does not count (erring strict): `https://host`
         * (443) and `host` (50000) still pair when their CA bundles differ, such as the same CAs in another order. Nor does it
         * count whether the endpoint is usable: two registrations with the same text for a host mean one server, even where poctos
         * dials neither.
         */
        fun sameServer(a: TalosCluster, b: TalosCluster): Boolean {
            if (a.id == b.id || a.caFingerprint.sha256Hex.equals(b.caFingerprint.sha256Hex, ignoreCase = true)) return true
            val mine = a.endpoints.mapNotNull(::hostOf).toSet()
            return b.endpoints.mapNotNull(::hostOf).any { it in mine }
        }

        /** The text of [endpoint]'s host, be it usable or not, lower-cased and without a trailing dot; null when it has none. */
        private fun hostOf(endpoint: String): String? =
            DefaultClusterSessions.hostOf(endpoint).lowercase().removeSuffix(".").ifEmpty { null }

        /** For a ticket whose cluster the window does not know (a test's forged ticket): admits nothing. */
        val NOWHERE: ConfirmedServer = ConfirmedServer(null, null)

        /**
         * `host:port` with a lower-case host and an explicit port, an IPv6 host in brackets; null when [endpoint] is none.
         * It reads an endpoint as [EndpointAddress.parse], the domain's copy of talos-kmp's `TalosEndpoint.parse`, which
         * the gateway connects with and the import checks with, and so names the address an attempt is
         * dialled at: `https://host` is `host:443` since talos-kmp 0.4.0, as `talosctl` dials it. Only the host's case is
         * folded on top, as a host name's case means nothing.
         */
        fun normalised(endpoint: String): String? = EndpointAddress.parse(endpoint)?.toString()?.lowercase()
    }
}
