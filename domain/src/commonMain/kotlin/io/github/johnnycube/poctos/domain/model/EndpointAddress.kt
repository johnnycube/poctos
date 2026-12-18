package io.github.johnnycube.poctos.domain.model

/**
 * The address poctos dials for an endpoint of a talosconfig: [host] and [port], read exactly as talos-kmp's
 * `TalosEndpoint.parse` reads it, which the gateway connects with and the import checks with. The forms are `host`,
 * `host:port`, `[v6]`, `[v6]:port` and a bare IPv6 address, each also as a URL, `https://host[:port]` ([writtenAsUrl]);
 * a port that is not given is 443 in a URL and 50000, apid's, otherwise. That is how `talosctl` dials them, and how
 * talos-kmp does since 0.4.0; before, a URL without a port was dialled at 50000.
 *
 * The domain has no library, so it keeps this copy of the library's reading. The gateway's tests hold it to the parser
 * (`EndpointAddressTest` in data-talos), and the write channel's tests hold the write fence's reading to it
 * (`ConfirmedServer`). It lets the screens show where an endpoint written as a URL goes, which the text alone does not
 * say.
 */
class EndpointAddress private constructor(
    /** The host as written, without brackets; its case is kept. */
    val host: String,
    val port: Int,
    /** Whether the endpoint was written as a URL, `https://host[:port]`, whose port is not apid's unless it names it. */
    val writtenAsUrl: Boolean,
) {
    /** Equal when the client dials the same address, as talos-kmp's endpoints: how it was written is not part of it. */
    override fun equals(other: Any?): Boolean = other is EndpointAddress && other.host == host && other.port == port

    override fun hashCode(): Int = host.hashCode() * 31 + port

    /** The address dialled, `host:port`, with brackets around an IPv6 address: as talos-kmp names it. */
    override fun toString(): String = if (':' in host) "[$host]:$port" else "$host:$port"

    companion object {
        /** apid's port, for an endpoint that names none and is not a URL. */
        const val APID_PORT: Int = 50000

        /** https's port, for an endpoint written as a URL that names none, as `talosctl` dials it. */
        const val URL_PORT: Int = 443

        private const val MAX_PORT = 65535
        private const val HTTPS = "https://"
        private val NAME_CHARACTERS = (('a'..'z') + ('A'..'Z') + ('0'..'9') + listOf('.', '-', '_')).toSet()
        private val ADDRESS_CHARACTERS = (('a'..'f') + ('A'..'F') + ('0'..'9') + listOf(':', '.')).toSet()

        /**
         * The address [text] is dialled at, or null where the library refuses it: a leading `https://` (in lower case
         * only) and trailing slashes go, `[v6]` and `[v6]:port` keep their brackets apart, one colon is `host:port`, more
         * than one a bare IPv6 address. A port is ASCII digits alone. A name has ASCII letters, digits, `.`, `-` and `_`, an
         * IPv6 address hex digits, `:` and `.` and no zone: anything else could be dialled as another host than it names.
         */
        fun parse(text: String): EndpointAddress? {
            val trimmed = text.trim()
            val url = trimmed.startsWith(HTTPS)
            val value = trimmed.removePrefix(HTTPS).trimEnd('/')
            val defaultPort = if (url) URL_PORT else APID_PORT
            if (value.isEmpty()) return null
            val (host, port) = if (value.startsWith("[")) {
                val close = value.indexOf(']')
                if (close <= 1) return null
                val rest = value.substring(close + 1)
                value.substring(1, close) to (if (rest.isEmpty()) defaultPort else port(rest.substringAfter(':', "").takeIf { rest[0] == ':' }) ?: return null)
            } else {
                when (value.count { it == ':' }) {
                    0 -> value to defaultPort
                    1 -> value.substringBefore(':') to (port(value.substringAfter(':')) ?: return null)
                    // A bare IPv6 address.
                    else -> value to defaultPort
                }
            }
            val allowed = if (':' in host) ADDRESS_CHARACTERS else NAME_CHARACTERS
            if (host.isEmpty() || host.any { it !in allowed } || port !in 1..MAX_PORT) return null
            return EndpointAddress(host, port, url)
        }

        /** [digits] as a number; `toIntOrNull` alone also takes a sign and the digits of other scripts. */
        private fun port(digits: String?): Int? = digits?.takeIf { all -> all.all { it in '0'..'9' } }?.toIntOrNull()
    }
}
