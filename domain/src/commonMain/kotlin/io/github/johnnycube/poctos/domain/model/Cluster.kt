package io.github.johnnycube.poctos.domain.model

import kotlin.jvm.JvmInline
import kotlin.time.Instant

@JvmInline
value class ClusterId(val value: String) {
    /**
     * Whether this is the demo cluster (spec, "The demo cluster"). The id alone says so, never a name, a host or a CA, which a
     * talosconfig could carry too: an import gives every cluster a random id of its own.
     */
    val isDemo: Boolean get() = this == DEMO

    companion object {
        /** The one id of the demo cluster, the same on every phone. */
        val DEMO: ClusterId = ClusterId("demo-cluster")
    }
}

/**
 * A Talos cluster as poctos stores it: one context of an imported talosconfig. Nothing here is secret. The client
 * certificate and its key live in the vault under [vaultRef]; the CA is public and pinned here, because it is the only
 * CA the connection trusts.
 */
data class TalosCluster(
    val id: ClusterId,
    /** The context name from the talosconfig, shown everywhere. */
    val name: String,
    /**
     * `host` or `host:port` (port 50000 when absent), as stored. What connects, asks or compares reads [usableEndpoints] instead.
     */
    val endpoints: List<String>,
    /** The context's default nodes. The first one that answers is asked cluster-wide questions such as the member list. */
    val nodes: List<String>,
    /** The Talos OS CA, PEM. The only trust anchor of this cluster's connections. */
    val caPem: String,
    val caFingerprint: CaFingerprint,
    /** What the client certificate says about itself, for the cluster screens. */
    val identity: IdentitySummary,
    val addedAt: Instant,
) {
    val vaultRef: VaultRef get() = VaultRef.forCluster(id)

    /**
     * The [endpoints] poctos dials, in their order: those that are an address ([EndpointAddress]). The import refuses any other, but
     * a cluster stored before it did goes on with the rest. The session gate, the gateway and the write fence all read this one list, so that
     * none of them knows an endpoint the others do not.
     */
    val usableEndpoints: List<String> get() = endpoints.filter { EndpointAddress.parse(it) != null }

    /** Why the cluster cannot connect when none of its endpoints is usable, with the first of them; null when one is. */
    val withoutUsableEndpoint: TalosFailure.InvalidEndpoint?
        get() = if (usableEndpoints.isEmpty()) endpoints.firstOrNull()?.let(TalosFailure::InvalidEndpoint) else null
}

/**
 * The public facts of a client certificate: its Talos roles, validity and key type. Read once at import from the
 * certificate, so the app can show and warn without decrypting anything.
 */
data class IdentitySummary(
    val roles: TalosRoles,
    val notAfter: Instant?,
    val keyAlgorithm: KeyAlgorithm,
)

enum class KeyAlgorithm { ED25519, ECDSA, RSA, UNKNOWN }

/** SHA-256 of a CA certificate's DER encoding, lower-case hex without separators. */
@JvmInline
value class CaFingerprint(val sha256Hex: String) {
    /** Groups of four for display, so users can compare fingerprints by eye. */
    val display: String get() = sha256Hex.chunked(DISPLAY_GROUP).joinToString(" ")

    private companion object {
        const val DISPLAY_GROUP = 4
    }
}

/** The address of a vault entry. Names an owner by its random id and a purpose; nothing secret. */
@JvmInline
value class VaultRef(val value: String) {
    /** Whether this is an entry [forCluster] names: the only ones `ClusterStore` may take for left behind. */
    val isClusterIdentity: Boolean get() = value.startsWith(CLUSTER_PREFIX) && value.endsWith(IDENTITY_SUFFIX)

    companion object {
        private const val CLUSTER_PREFIX = "cluster/"
        private const val IDENTITY_SUFFIX = "/talos-identity"

        /** The client certificate and key of a cluster. */
        fun forCluster(id: ClusterId): VaultRef = VaultRef("$CLUSTER_PREFIX${id.value}$IDENTITY_SUFFIX")
    }
}

/**
 * A secret that must not end up in logs, `toString` output or saved state by accident. [toString] hides it and
 * [equals] compares without an early exit.
 */
class SecretValue(private val value: String) {
    /** The plain value. Call it only where the value leaves the process or enters the vault. */
    fun reveal(): String = value

    val isEmpty: Boolean get() = value.isEmpty()

    override fun toString(): String = "SecretValue(***)"

    override fun equals(other: Any?): Boolean {
        if (other !is SecretValue) return false
        val a = value
        val b = other.value
        var diff = a.length xor b.length
        for (i in 0 until minOf(a.length, b.length)) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }

    override fun hashCode(): Int = 0
}

/** What the vault stores. One kind today: the client identity of a Talos context. */
sealed interface VaultSecret {
    /** The client certificate (PEM, public) and its private key (PEM, secret). */
    data class TalosIdentity(val certificatePem: String, val privateKeyPem: SecretValue) : VaultSecret
}

sealed interface VaultState {
    data object Locked : VaultState

    data object Unlocked : VaultState
}
