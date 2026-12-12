package io.github.johnnycube.poctos.domain.model

// Where a cluster's Kubernetes API is served, as its Talos nodes say, for the link to pock8s (spec, "Open in pock8s").

/** A host and a port as a node reports them, unchecked: untrusted text until [KubernetesServer.of] has read it. */
data class ReportedServer(val host: String, val port: Long)

/**
 * The address of a Kubernetes API server, checked: the only thing poctos hands to pock8s. It comes from a node, so it is
 * a name or an IP address by an allow-list of characters, never a URL to be taken apart, and never this device itself.
 */
class KubernetesServer private constructor(
    /** A DNS name or an IP address in lower case, without brackets or a trailing dot. */
    val host: String,
    val port: Int,
) {
    /**
     * `https://host[:port]`, an IPv6 address in brackets. 443 is left out: a node cannot tell `https://host` from
     * `https://host:443`, and the first is what `talosctl kubeconfig` writes for an endpoint without a port.
     */
    val url: String get() = HTTPS + (if (':' in host) "[$host]" else host) + (if (port == HTTPS_PORT) "" else ":$port")

    override fun equals(other: Any?): Boolean = other is KubernetesServer && other.host == host && other.port == port

    override fun hashCode(): Int = host.hashCode() * 31 + port

    override fun toString(): String = url

    companion object {
        /** The longest address the contract with pock8s allows. */
        const val MAX_URL_LENGTH: Int = 255

        private const val HTTPS = "https://"
        private const val HTTPS_PORT = 443
        private const val MAX_PORT = 65535L
        private const val MAX_NAME = 253
        private const val MAX_LABEL = 63
        private const val IPV4_PARTS = 4
        private const val IPV6_GROUPS = 8
        private const val MAX_BYTE = 255
        private const val LOOPBACK_NET = 127

        /** Null for anything but a DNS name or an IP address that another device can have, and a port from 1 to 65535. */
        fun of(host: String, port: Long): KubernetesServer? {
            // The length first: nothing below looks at a text longer than a name with its trailing dot.
            if (host.length > MAX_NAME + 1 || port !in 1L..MAX_PORT) return null
            if (host.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it !in "-.:" }) return null
            val lower = host.lowercase()
            val read = when {
                ':' in lower -> lower.takeIf { ipv6(it)?.let(::isElsewhere) == true }
                ipv4(lower) != null -> lower.takeIf { isElsewhere(ipv4(it)!!) }
                else -> lower.removeSuffix(".").takeIf(::isName)
            } ?: return null
            return KubernetesServer(read, port.toInt()).takeIf { it.url.length <= MAX_URL_LENGTH }
        }

        /** Letters, digits and hyphens; not a number at its end, which resolvers read as an IPv4 address, nor a local name. */
        private fun isName(name: String): Boolean {
            val labels = name.split('.')
            val last = labels.last()
            return name.length <= MAX_NAME &&
                labels.all { it.length in 1..MAX_LABEL && !it.startsWith('-') && !it.endsWith('-') } &&
                last != "localhost" &&
                !last.all { it in '0'..'9' } &&
                !(last.startsWith("0x") && last.drop(2).all { it in '0'..'9' || it in 'a'..'f' })
        }

        /** Four decimal numbers without leading zeros, which some readers take for octal. */
        private fun ipv4(text: String): List<Int>? {
            val parts = text.split('.')
            if (parts.size != IPV4_PARTS) return null
            return parts.map { part ->
                if (part.length !in 1..3 || part.any { it !in '0'..'9' } || (part.length > 1 && part[0] == '0')) return null
                part.toInt().takeIf { it <= MAX_BYTE } ?: return null
            }
        }

        /** The eight groups of an IPv6 address; its last two may be written as an IPv4 address. */
        private fun ipv6(text: String): List<Int>? {
            val halves = text.split("::")
            if (halves.size > 2) return null
            val head = groups(halves[0], last = halves.size == 1) ?: return null
            if (halves.size == 1) return head.takeIf { it.size == IPV6_GROUPS }
            val tail = groups(halves[1], last = true) ?: return null
            val zeros = IPV6_GROUPS - head.size - tail.size
            return if (zeros < 1) null else head + List(zeros) { 0 } + tail
        }

        private fun groups(text: String, last: Boolean): List<Int>? {
            if (text.isEmpty()) return emptyList()
            val parts = text.split(':')
            return parts.flatMapIndexed { index, part ->
                if (last && index == parts.lastIndex && '.' in part) {
                    val (a, b, c, d) = ipv4(part) ?: return null
                    listOf(a * 256 + b, c * 256 + d)
                } else {
                    // Hex digits only: toIntOrNull also reads a sign, and "-1" is no group.
                    if (part.length !in 1..4 || part.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
                    listOf(part.toInt(radix = 16))
                }
            }
        }

        private fun isElsewhere(bytesOrGroups: List<Int>): Boolean {
            if (bytesOrGroups.size == IPV4_PARTS) return bytesOrGroups[0] != LOOPBACK_NET && bytesOrGroups.any { it != 0 }
            val head = bytesOrGroups.take(5)
            val mapped = bytesOrGroups[5]
            // An IPv4 address within an IPv6 one (::ffff:a.b.c.d, and the old ::a.b.c.d) is judged as the IPv4 address; :: and
            // ::1 are the second form with 0.0.0.0 and 0.0.0.1.
            if (head.any { it != 0 } || (mapped != 0 && mapped != 0xffff)) return true
            val (high, low) = bytesOrGroups.takeLast(2)
            if (high == 0 && low <= 1) return false
            return isElsewhere(listOf(high / 256, high % 256, low / 256, low % 256))
        }
    }
}

/** What poctos found out about where a cluster's Kubernetes API is served. */
sealed interface KubernetesApi {
    /** The address to name the cluster by; null when there is none to show. */
    val server: KubernetesServer?

    /** The cluster's endpoint, the address `talosctl kubeconfig` writes. */
    data class ClusterEndpoint(override val server: KubernetesServer) : KubernetesApi

    /** One control plane node's own API server: no node named the endpoint, so pock8s may know the cluster by another address. */
    data class ApiServer(override val server: KubernetesServer) : KubernetesApi

    /** No node that answered named one, or none can be reached. */
    data object Unknown : KubernetesApi {
        override val server: KubernetesServer? = null
    }
}

/** What poctos can do with the pock8s on this device. */
enum class Pock8sState {
    /** Not there, or switched off in Android's settings: nothing to open. */
    NOT_INSTALLED,

    /** An app with pock8s's name that its developer did not sign. It is told nothing and not opened. */
    FOREIGN_SIGNER,

    /** pock8s, but a version without the entry that takes an address. It can be opened, not told a cluster. */
    WITHOUT_ENTRY,

    READY,
}
