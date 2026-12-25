package io.github.johnnycube.poctos.domain.model

/**
 * Everything that can go wrong between the app and a Talos node, in words the UI can act on.
 *
 * Each member maps to one distinct screen state, which is why "unreachable", "permission denied" and "vault locked" are
 * never folded into a generic error. The gateway translates `TalosException`s into these; a `CancellationException` is
 * never translated, it propagates. Members carry no credentials, so a failure can be shown and logged safely; texts
 * that come from a server (a gRPC status message) are length-capped by the gateway and drawn as untrusted text.
 */
sealed interface TalosFailure {
    /** Credentials are needed and the vault is locked. The lock screen resolves it. */
    data object VaultLocked : TalosFailure

    /** The user cancelled the biometric or device credential prompt. */
    data object AuthenticationCancelled : TalosFailure

    /**
     * The vault key can never be used again, typically because the screen lock was removed; enrolling biometrics or
     * changing the PIN does not cause it. Talosconfigs must be imported again.
     */
    data object VaultKeyInvalidated : TalosFailure

    /** The vault's file is damaged, or sealed by another key: trying again does not help. */
    data object VaultDamaged : TalosFailure

    /**
     * The vault is open, but has no entry for this one cluster, or one that does not decrypt: trying again does not help. The
     * cluster has to be removed and its talosconfig imported again; nothing is deleted by itself.
     */
    data object ClientKeyUnreadable : TalosFailure

    /** The vault's file could not be read or written now. It says nothing about what is in it. */
    data object VaultFileUnavailable : TalosFailure

    /** Android's Keystore gave no answer, or refused the key without saying that it is lost. */
    data object KeystoreUnavailable : TalosFailure

    /** The vault key needs a PIN, pattern or password, and the device has none. */
    data object NoScreenLock : TalosFailure

    /** The device has no secure hardware for keys, and the app accepts no others. No try and no reset changes that. */
    data object SoftwareKeysOnly : TalosFailure

    /** Android takes no more tries for now, or none before the phone itself was unlocked. It says nothing about the key. */
    data object TooManyTries : TalosFailure

    /** Android's prompt ran out of time or could not be shown. It says nothing about the key. */
    data object PromptClosed : TalosFailure

    /** A reset could not delete everything. Doing it again goes on where it stopped. */
    data object ResetIncomplete : TalosFailure

    /**
     * No endpoint answered, or TLS failed (an untrusted server certificate looks the same to the client library).
     * [detail] is the library's short reason, never a credential.
     */
    data class Unreachable(val detail: String? = null) : TalosFailure

    /**
     * The endpoint answered, but not in TLS 1.3: it refused the handshake for its version or offered an older one.
     * apid always speaks TLS 1.3, so something other than apid answers there: a proxy or load balancer that ends TLS
     * itself, or a firewall that inspects TLS, as some company and hotel networks have. Not a connection that may come
     * back by itself: asking again fails the same way until the endpoint or the network changes. [detail] is the library's short reason, never a credential.
     *
     * [everyEndpoint] says that every endpoint of the cluster refused for the TLS version. False when another one failed
     * otherwise, for example out of reach while its node reboots: the library reports the TLS version first, but the
     * other endpoint may answer again soon.
     */
    data class TlsVersionUnsupported(val everyEndpoint: Boolean, val detail: String? = null) : TalosFailure

    /**
     * The endpoint answered with a certificate of the cluster's CA that does not name [host], the host poctos dialled.
     * Talos puts the node's addresses and `machine.certSANs` into apid's certificate, so this is an endpoint at another
     * name or address, a load balancer, a port forward or a DNS name, that `certSANs` lacks; adding [host] there fixes
     * it without a reboot, asking again does not. Nothing was sent. [certificateNames] are the names the certificate
     * has, text of the server's certificate: untrusted, at most 16, each capped by the gateway.
     *
     * [everyEndpoint] says that every endpoint of the cluster failed so. False when another one failed otherwise, out of
     * reach for example: that one may answer again soon.
     */
    data class ServerNameMismatch(val host: String, val certificateNames: List<String>, val everyEndpoint: Boolean) : TalosFailure

    data object Timeout : TalosFailure

    /**
     * Nobody answered a question that any node can answer, the list of the machines: not the [nodes] of the talosconfig, asked
     * in this order, nor the endpoint itself, asked last. [failure] is the first one's, always one of the connection: when
     * any node said more, its own failure is shown instead, and the plain one when a node answered with an empty list.
     */
    data class NoNodeAnswered(val nodes: List<String>, val failure: TalosFailure) : TalosFailure

    /**
     * The machine has no name a call could give apid ([NodeName]): no usable address, and a hostname that is empty or has a character
     * that cannot be sent. Nothing was sent, and asking again cannot help: only another name in discovery or the talosconfig does.
     */
    data object UnaskableNode : TalosFailure

    /** apid did not accept the client certificate: expired, revoked by a new CA, or from another cluster. */
    data object Unauthenticated : TalosFailure

    /** The certificate's role does not allow the call. [message] is the server's (untrusted). */
    data class PermissionDenied(val message: String) : TalosFailure

    data class NotFound(val message: String) : TalosFailure

    /**
     * The node does not have the resource [type] (`Disks.block.talos.dev`): its Talos is older or newer than the one
     * the app reads it from. Not a refusal and not a fault: asking again answers the same until the node is upgraded.
     */
    data class UnknownResourceType(val type: String) : TalosFailure

    /**
     * [host] is on the local network and Android 17 blocks it until the user allows local network access. Checked before
     * connecting, so no request was sent; never folded into [Unreachable], because a retry cannot help before the user acts.
     */
    data class LocalNetworkDenied(val host: String, val permission: LocalNetworkPermission) : TalosFailure

    /** Any other gRPC status. [status] is its name, [message] the server's text (untrusted). */
    data class Server(val status: String, val message: String) : TalosFailure

    /** The node answered with something the client cannot decode. */
    data class Protocol(val message: String) : TalosFailure

    data class UnknownCluster(val id: ClusterId) : TalosFailure

    /**
     * The cluster has no endpoint poctos can dial ([TalosCluster.usableEndpoints]); [endpoint] is the first, as stored. Only a cluster
     * from before the import refused such an endpoint has one, and one usable endpoint beside it is enough to connect.
     */
    data class InvalidEndpoint(val endpoint: String) : TalosFailure

    /** The talosconfig could not be read at all. Problems of one context are import issues, not failures. */
    data class InvalidTalosconfig(val reason: String) : TalosFailure

    /** Anything not covered above. [message] must not contain secrets. */
    data class Unexpected(val message: String) : TalosFailure

    /**
     * True for failures where a retry may help on its own: the network, not the configuration. Not
     * [TlsVersionUnsupported], which asking again does not heal. A [ServerNameMismatch] beside an endpoint out of reach
     * counts: talos-kmp names the missing name over the endpoint that did not answer, and the machine is just as out of
     * reach, such as while it reboots. On every endpoint it is a setup to fix and does not count.
     */
    val isConnectivity: Boolean
        get() = this is Unreachable || this == Timeout || this is NoNodeAnswered || (this is ServerNameMismatch && !everyEndpoint)

    /**
     * True for failures that asking again repeats until something outside the app changes: every endpoint refused for
     * the TLS version, every endpoint's certificate lacks its name, the node refused the client certificate, the machine has
     * no name to ask it by, or no stored endpoint is usable. "Every 30 s" pauses on them and on nothing else that a call answers; an endpoint out of reach, such as a node that
     * reboots, may answer again soon.
     */
    val repeatsUntilFixed: Boolean
        get() = (this is TlsVersionUnsupported && everyEndpoint) || (this is ServerNameMismatch && everyEndpoint) ||
            this == Unauthenticated || this == UnaskableNode || this is InvalidEndpoint

    /** True when the machine itself said nothing, so its state is unknown, not failed: out of reach, or never asked. */
    val gaveNoAnswer: Boolean get() = isConnectivity || this == UnaskableNode
}

/**
 * Result of a one-shot call. A typed failure is part of the contract of every port; an exception would hide it.
 */
sealed interface Outcome<out T> {
    data class Success<out T>(val value: T) : Outcome<T>

    data class Failure(val failure: TalosFailure) : Outcome<Nothing>

    fun getOrNull(): T? = (this as? Success)?.value

    fun failureOrNull(): TalosFailure? = (this as? Failure)?.failure
}

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Success -> Outcome.Success(transform(value))
    is Outcome.Failure -> this
}

inline fun <T, R> Outcome<T>.flatMap(transform: (T) -> Outcome<R>): Outcome<R> = when (this) {
    is Outcome.Success -> transform(value)
    is Outcome.Failure -> this
}

fun TalosFailure.asOutcome(): Outcome<Nothing> = Outcome.Failure(this)
