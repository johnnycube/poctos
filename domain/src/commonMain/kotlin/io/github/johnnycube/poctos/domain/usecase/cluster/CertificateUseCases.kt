package io.github.johnnycube.poctos.domain.usecase.cluster

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.CertificateExpiry
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.port.CertificateDates
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import kotlin.time.Clock

/**
 * Whether the client certificate of [TalosCluster] expires within [CertificateExpiry.WarningPeriod] (30 days) or the
 * CA within [CertificateExpiry.CaWarningPeriod] (90 days, Q62), or either has expired (P3-5, Q57). Reads nothing
 * secret and asks no node: the client certificate's date was stored at the import, the CA is stored as it is.
 */
@Inject
class CheckCertificates(private val dates: CertificateDates, private val clock: Clock) {
    suspend operator fun invoke(cluster: TalosCluster): List<CertificateNotice> =
        CertificateExpiry.notices(cluster.identity.notAfter, dates.notAfter(cluster.caPem), clock.now())
}

/** [CheckCertificates] for a cluster by its id, for the member list; none for a cluster that is gone. */
@Inject
class LoadCertificateNotices(private val clusters: ClusterRepository, private val check: CheckCertificates) {
    suspend operator fun invoke(id: ClusterId): List<CertificateNotice> = clusters.find(id)?.let { check(it) }.orEmpty()
}
