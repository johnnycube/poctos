package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.CertificateSummary
import io.github.johnnycube.poctos.domain.model.ContextCredentials
import io.github.johnnycube.poctos.domain.model.ContextPreview
import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.port.TalosconfigReader
import io.github.johnnycube.taloskmp.client.TalosEndpoint
import io.github.johnnycube.taloskmp.config.TalosContext
import io.github.johnnycube.taloskmp.config.TalosSignIn
import io.github.johnnycube.taloskmp.config.Talosconfig
import io.github.johnnycube.taloskmp.config.TalosconfigException
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

/**
 * The talosconfig reader of the import: talos-kmp parses the file, this checks every context the way Talos would at the
 * first call, so the review can say what is wrong before anything is stored. The CA, the certificate and the key must
 * be there and belong together; the certificate's subject organizations are its Talos roles. A context that signs in
 * another way, through Omni above all, is refused for that alone.
 *
 * Nothing is kept: the preview carries the material the user may import, and the text is dropped when the caller drops
 * it. Messages never quote the input, which holds a private key.
 */
class TalosconfigImport(private val clock: Clock, private val ioContext: CoroutineContext) : TalosconfigReader {
    override suspend fun read(source: TalosconfigText): Outcome<TalosconfigPreview> = withContext(ioContext) {
        val config = try {
            Talosconfig.parse(source.text.reveal())
        } catch (e: TalosconfigException) {
            return@withContext Outcome.Failure(TalosFailure.InvalidTalosconfig(e.message ?: "not a talosconfig"))
        }
        if (config.contexts.isEmpty()) {
            return@withContext Outcome.Failure(TalosFailure.InvalidTalosconfig("the talosconfig has no contexts"))
        }
        val contexts = config.contexts.values.sortedBy { it.name }.map(::preview)
        Outcome.Success(TalosconfigPreview(config.currentContext?.takeIf { it.isNotEmpty() }, contexts))
    }

    private fun preview(context: TalosContext): ContextPreview {
        signInIssue(context)?.let { issue ->
            // Nothing of it is read or carried: no CA, no certificate, no key, so nothing secret stays in the preview.
            return ContextPreview(context.name, context.endpoints, context.nodes, null, null, listOf(issue), null)
        }
        val issues = mutableListOf<ImportIssue>()
        if (context.endpoints.isEmpty()) issues += ImportIssue.NO_ENDPOINTS
        // A node is sent as gRPC metadata and stored in a newline-separated column: whitespace in one is never valid.
        if (context.endpoints.any { !validEndpoint(it) } || context.nodes.any { node -> node.isBlank() || node.any(Char::isWhitespace) }) {
            issues += ImportIssue.BAD_ENDPOINT
        }

        val ca = context.caPem?.let { pem -> runCatching { Certificates.certificates(pem).firstOrNull() }.getOrNull() }
        when {
            context.caPem == null -> issues += ImportIssue.NO_CA
            ca == null -> issues += ImportIssue.BAD_CA
        }

        val certificate = context.certificatePem?.let { pem -> runCatching { Certificates.certificates(pem).firstOrNull() }.getOrNull() }
        when {
            context.certificatePem == null -> issues += ImportIssue.NO_CERTIFICATE
            certificate == null -> issues += ImportIssue.BAD_CERTIFICATE
        }

        val key = context.privateKeyPem?.let { pem -> runCatching { Certificates.privateKey(pem) }.getOrNull() }
        when {
            context.privateKeyPem == null -> issues += ImportIssue.NO_KEY
            key == null -> issues += ImportIssue.UNSUPPORTED_KEY
            certificate != null && !Certificates.matches(key, certificate) -> issues += ImportIssue.KEY_MISMATCH
        }

        var summary: CertificateSummary? = null
        if (certificate != null) {
            if (ca != null && !Certificates.isIssuedBy(certificate, ca)) issues += ImportIssue.NOT_ISSUED_BY_CA
            val notBefore = certificate.notBefore.toInstant().toKotlinInstant()
            val notAfter = certificate.notAfter.toInstant().toKotlinInstant()
            val now: Instant = clock.now()
            if (now > notAfter) issues += ImportIssue.CERTIFICATE_EXPIRED
            if (now < notBefore) issues += ImportIssue.CERTIFICATE_NOT_YET_VALID
            val organizations = Certificates.organizations(certificate)
            if (!organizations.all(TalosRoles::storable)) issues += ImportIssue.BAD_ROLE_NAME
            summary = CertificateSummary(
                roles = TalosRoles.fromOrganizations(organizations),
                commonName = Certificates.commonName(certificate),
                notBefore = notBefore,
                notAfter = notAfter,
                keyAlgorithm = Certificates.keyAlgorithm(certificate),
            )
        }

        val credentials = if (context.caPem != null && context.certificatePem != null && context.privateKeyPem != null) {
            ContextCredentials(
                checkNotNull(context.caPem),
                checkNotNull(context.certificatePem),
                SecretValue(checkNotNull(context.privateKeyPem)),
            )
        } else {
            null
        }
        return ContextPreview(
            name = context.name,
            endpoints = context.endpoints,
            nodes = context.nodes,
            caFingerprint = ca?.let(Certificates::fingerprint),
            certificate = summary,
            issues = issues.distinct(),
            credentials = credentials,
        )
    }

    /**
     * Why a context that does not reach the machines with its client certificate alone cannot be used (P2-11, Q144), or
     * null. A SideroV1 key is Omni's sign-in; a user name and password or an unknown method is another; the sign-in is
     * the reason first. With no sign-in of its own, a `cluster` names a cluster for Omni's proxy to route to (review
     * L4). talos-kmp keeps only the kind of `auth`, never the identity or a password.
     */
    private fun signInIssue(context: TalosContext): ImportIssue? = when (context.signIn) {
        TalosSignIn.SIDERO_V1 -> ImportIssue.SIGNS_IN_THROUGH_OMNI
        TalosSignIn.NONE -> if (context.cluster != null) ImportIssue.ROUTES_THROUGH_OMNI else null
        else -> ImportIssue.UNSUPPORTED_SIGN_IN
    }

    private fun validEndpoint(text: String): Boolean = try {
        TalosEndpoint.parse(text)
        true
    } catch (_: IllegalArgumentException) {
        false
    }
}
