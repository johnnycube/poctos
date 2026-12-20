package io.github.johnnycube.poctos.domain.model

import kotlin.time.Instant

/**
 * A talosconfig as the user handed it over, by file or by paste. The whole text is secret: it holds private keys.
 */
class TalosconfigText(val text: SecretValue) {
    override fun toString(): String = "TalosconfigText(***)"
}

/** What a talosconfig holds, context by context, before anything is stored. */
data class TalosconfigPreview(
    /** The context `talosctl` would use; preselected in the review. */
    val currentContext: String?,
    val contexts: List<ContextPreview>,
)

/**
 * One context of a talosconfig, read for the review screen: where it connects, what the CA is, and what the client
 * certificate may do. [credentials] carries the material the import stores; its [toString] hides the key.
 */
data class ContextPreview(
    val name: String,
    val endpoints: List<String>,
    val nodes: List<String>,
    val caFingerprint: CaFingerprint?,
    val certificate: CertificateSummary?,
    val issues: List<ImportIssue>,
    val credentials: ContextCredentials?,
    /** The entries of [endpoints] and [nodes] that [ImportIssue.BAD_ENDPOINT] is about; untrusted text. */
    val badEntries: List<String> = emptyList(),
) {
    /** A context with a blocking issue cannot be imported; the review shows why. */
    val importable: Boolean get() = issues.none { it.blocks } && credentials != null && caFingerprint != null

    val roles: TalosRoles get() = certificate?.roles ?: TalosRoles(emptySet())
}

/** The public facts of a context's client certificate. */
data class CertificateSummary(
    val roles: TalosRoles,
    /** The subject's common name, as the certificate states it (untrusted text). */
    val commonName: String?,
    val notBefore: Instant?,
    val notAfter: Instant?,
    val keyAlgorithm: KeyAlgorithm,
)

/** CA, certificate and key of a context, ready for the vault. The key is a [SecretValue]. */
class ContextCredentials(val caPem: String, val certificatePem: String, val privateKeyPem: SecretValue) {
    override fun toString(): String = "ContextCredentials(key=***)"
}

/** Why a context cannot be imported as it is, or what the user should know before importing it. */
enum class ImportIssue(val blocks: Boolean) {
    NO_ENDPOINTS(blocks = true),

    /** An endpoint that cannot be dialled, or a node that names no machine or several ([NodeName]): [ContextPreview.badEntries]. */
    BAD_ENDPOINT(blocks = true),
    NO_CA(blocks = true),
    BAD_CA(blocks = true),
    NO_CERTIFICATE(blocks = true),
    BAD_CERTIFICATE(blocks = true),
    NO_KEY(blocks = true),

    /** A role name of the certificate holds a line break or a null character, which poctos cannot keep. */
    BAD_ROLE_NAME(blocks = true),

    /** The key is not Ed25519, ECDSA or RSA, or not an unencrypted PEM key. */
    UNSUPPORTED_KEY(blocks = true),

    /** The key does not belong to the certificate. */
    KEY_MISMATCH(blocks = true),

    /** The certificate was not issued by the context's CA; Talos would refuse it. */
    NOT_ISSUED_BY_CA(blocks = true),

    CERTIFICATE_EXPIRED(blocks = false),
    CERTIFICATE_NOT_YET_VALID(blocks = false),

    /** A cluster with this context name and CA is already stored. Importing adds a second one. */
    ALREADY_IMPORTED(blocks = false),

    /**
     * The context signs in through Omni: a SideroV1 key that a browser login registered, and Omni's
     * endpoint with the public web PKI. poctos connects to the machines with a client certificate and the context's CA
     * alone, so it cannot use it. Reported alone: the parts it lacks (CA, certificate, key) are not the reason.
     */
    SIGNS_IN_THROUGH_OMNI(blocks = true),

    /**
     * The context signs in with no key of Omni's but names a `cluster` for Omni's proxy to route to. poctos
     * connects to the machines directly and routes nothing, so it cannot use it, even with a client certificate.
     * Reported alone.
     */
    ROUTES_THROUGH_OMNI(blocks = true),

    /** The context signs in another way, a user name and password or a method `talosctl` does not know. Reported alone. */
    UNSUPPORTED_SIGN_IN(blocks = true),
}
