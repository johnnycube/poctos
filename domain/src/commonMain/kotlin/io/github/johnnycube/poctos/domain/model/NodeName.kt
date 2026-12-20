package io.github.johnnycube.poctos.domain.model

/**
 * The names a call can give apid for the machine it is for, the `node` metadata: an address or a hostname of printable ASCII,
 * without a space. A comma would name several machines, and no name at all none.
 *
 * Such a name comes from a talosconfig or from cluster discovery, so it can be anything. talos-kmp throws on one it does not send,
 * before any call. The domain has no library, so it keeps this copy of its rule, which the gateway asks before every call; the
 * gateway's tests hold it to the library (`TalosSessionTest` in data-talos).
 */
object NodeName {
    fun isAskable(text: String): Boolean = text.isNotEmpty() && text.all { it in '!'..'~' && it != ',' }
}
