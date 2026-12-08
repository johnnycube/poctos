package io.github.johnnycube.poctos.domain.model

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Which certificate of a talosconfig a [CertificateNotice] is about. */
enum class CertificateKind {
    /** The client certificate, which Talos refuses once it has expired. */
    CLIENT,

    /** The cluster's CA, the only one the connection trusts: once it expired, no node's certificate verifies. */
    CA,
}

/** A certificate of a cluster's talosconfig that expires soon ([expired] false) or has expired, with its date. */
data class CertificateNotice(val kind: CertificateKind, val notAfter: Instant, val expired: Boolean)

/**
 * When the app starts to warn about a certificate that expires. Not decided by the owner; the default is 30 days:
 * `talosctl config new` and the admin talosconfig issue certificates for a year, and a month leaves time to issue a new
 * one and import it before the old one is refused. Certificates of the machines are not read: `os:reader` may not read
 * them (Q57).
 */
object CertificateExpiry {
    val WarningPeriod: Duration = 30.days

    /** The notices of a client certificate and a CA valid until the given dates at [now], expired first, client first. */
    fun notices(clientNotAfter: Instant?, caNotAfter: Instant?, now: Instant): List<CertificateNotice> =
        listOfNotNull(notice(CertificateKind.CLIENT, clientNotAfter, now), notice(CertificateKind.CA, caNotAfter, now))
            .sortedBy { !it.expired }

    private fun notice(kind: CertificateKind, notAfter: Instant?, now: Instant): CertificateNotice? = when {
        notAfter == null -> null
        now > notAfter -> CertificateNotice(kind, notAfter, expired = true)
        notAfter - now <= WarningPeriod -> CertificateNotice(kind, notAfter, expired = false)
        else -> null
    }
}
