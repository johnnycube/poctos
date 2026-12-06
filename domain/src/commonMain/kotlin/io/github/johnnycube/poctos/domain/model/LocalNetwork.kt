package io.github.johnnycube.poctos.domain.model

/**
 * Where a cluster's host sits, as far as the host text alone can tell. Android 17 gates the local network behind a
 * runtime permission for apps that target it (developer.android.com/privacy-and-security/local-network-permission), and
 * homelab clusters live exactly there, so the app must know before it connects whether it has to ask.
 */
enum class HostLocality {
    /** This device: `127.0.0.0/8`, `0.0.0.0/8`, `::1`, `::`, `localhost`. Android does not count it as local network. */
    LOOPBACK,

    /** In a range Android defines as local network, or an mDNS `.local` name. Needs the permission. */
    LOCAL,

    /** An IP literal outside those ranges, or a name under `.invalid`, which never resolves. */
    REMOTE,

    /** A DNS name. Only the addresses it resolves to say whether it is local. */
    NAME,
}

/**
 * Classifies hosts by the ranges of Android's local network definition
 * (developer.android.com/privacy-and-security/local-network-definition):
 *
 * - IPv4: `10/8`, `172.16/12`, `192.168/16` (RFC 1918), `169.254/16` (link-local), `100.64/10` (CGNAT), multicast
 *   `224/4` and the broadcast address `255.255.255.255`.
 * - IPv6: link-local `fe80::/10` and multicast `ff00::/8`. Unique local addresses `fc00::/7` are not named by the
 *   definition, which speaks of "directly-connected routes"; a ULA is used for exactly that, so it counts as local, and
 *   the cost of a wrong guess is one permission prompt, not a blocked cluster.
 * - IPv4-mapped IPv6 addresses (`::ffff:192.168.1.10`) are classified as the IPv4 address they carry.
 *
 * Pure text, no resolver: names and addresses outside the ranges are left to the platform ([HostLocality.NAME],
 * [HostLocality.REMOTE]).
 */
object LocalNetworkAddresses {
    fun classify(host: String): HostLocality {
        val text = host.trim().removePrefix("[").removeSuffix("]").substringBefore('%').trimEnd('.').lowercase()
        parseIpv4(text)?.let { return classifyIpv4(it) }
        parseIpv6(text)?.let { return classifyIpv6(it) }
        return when {
            text == "localhost" || text.endsWith(".localhost") -> HostLocality.LOOPBACK
            // mDNS: resolving a .local name already needs the permission.
            text == "local" || text.endsWith(".local") -> HostLocality.LOCAL
            // RFC 6761: never resolves, so never local; the debug build's demo clusters live there.
            text == "invalid" || text.endsWith(".invalid") -> HostLocality.REMOTE
            else -> HostLocality.NAME
        }
    }

    /** True for an IP literal in a local range. Names and loopback are false. */
    fun isLocalAddress(address: String): Boolean {
        val text = address.removePrefix("[").removeSuffix("]").substringBefore('%')
        val locality = parseIpv4(text)?.let(::classifyIpv4) ?: parseIpv6(text)?.let(::classifyIpv6)
        return locality == HostLocality.LOCAL
    }

    private fun classifyIpv4(a: IntArray): HostLocality = when {
        a[0] == 127 || a[0] == 0 -> HostLocality.LOOPBACK
        a[0] == 10 -> HostLocality.LOCAL
        a[0] == 172 && a[1] in 16..31 -> HostLocality.LOCAL
        a[0] == 192 && a[1] == 168 -> HostLocality.LOCAL
        a[0] == 169 && a[1] == 254 -> HostLocality.LOCAL
        a[0] == 100 && a[1] in 64..127 -> HostLocality.LOCAL
        a[0] in 224..239 -> HostLocality.LOCAL
        a.all { it == 255 } -> HostLocality.LOCAL
        else -> HostLocality.REMOTE
    }

    private fun classifyIpv6(b: IntArray): HostLocality {
        val firstTenZero = (0 until 10).all { b[it] == 0 }
        return when {
            firstTenZero && b[10] == 0xff && b[11] == 0xff -> classifyIpv4(b.copyOfRange(12, 16))
            (0 until 15).all { b[it] == 0 } && (b[15] == 1 || b[15] == 0) -> HostLocality.LOOPBACK
            b[0] == 0xfe && (b[1] and 0xc0) == 0x80 -> HostLocality.LOCAL
            (b[0] and 0xfe) == 0xfc -> HostLocality.LOCAL
            b[0] == 0xff -> HostLocality.LOCAL
            else -> HostLocality.REMOTE
        }
    }

    /** Four decimal octets, nothing else: the short and octal forms some resolvers accept are names here. */
    private fun parseIpv4(text: String): IntArray? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        return IntArray(4) { index ->
            val part = parts[index]
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
            part.toInt().takeIf { it <= 255 } ?: return null
        }
    }

    /** RFC 4291 text form, with at most one `::` and an optional dotted IPv4 tail. Returns 16 bytes. */
    private fun parseIpv6(text: String): IntArray? {
        if (':' !in text) return null
        val halves = text.split("::")
        if (halves.size > 2) return null
        val head = groups(halves[0]) ?: return null
        val tail = if (halves.size == 2) groups(halves[1]) ?: return null else emptyList()
        val total = head.size + tail.size
        if (halves.size == 1 && total != 8) return null
        if (halves.size == 2 && total > 7) return null
        val words = head + List(8 - total) { 0 } + tail
        return IntArray(16) { index -> (words[index / 2] shr (if (index % 2 == 0) 8 else 0)) and 0xff }
    }

    /** The 16-bit groups of one side of `::`; a dotted IPv4 tail counts as two. */
    private fun groups(side: String): List<Int>? {
        if (side.isEmpty()) return emptyList()
        val parts = side.split(':')
        val words = mutableListOf<Int>()
        parts.forEachIndexed { index, part ->
            if (index == parts.lastIndex && '.' in part) {
                val v4 = parseIpv4(part) ?: return null
                words += (v4[0] shl 8) or v4[1]
                words += (v4[2] shl 8) or v4[3]
            } else {
                if (part.isEmpty() || part.length > 4) return null
                words += part.toIntOrNull(16) ?: return null
            }
        }
        return words
    }
}

/** The app's local network permission on this device. */
enum class LocalNetworkPermission {
    /** The platform does not gate the local network: Android before 17, an app targeting less, or another platform. */
    NOT_REQUIRED,

    GRANTED,

    /** Never asked. The app explains why first, then shows the system dialog. */
    NOT_ASKED,

    /** Denied, and the system dialog can still be shown. */
    DENIED,

    /** Denied for good ("don't ask again"): the system no longer shows its dialog, only the app's settings can grant it. */
    DENIED_PERMANENTLY,
    ;

    /** True while connections to the local network fail. */
    val blocksLocalNetwork: Boolean get() = this == NOT_ASKED || this == DENIED || this == DENIED_PERMANENTLY
}
