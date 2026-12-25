package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.IdentitySummary
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.port.DemoCluster
import kotlin.time.Instant

/**
 * The demo cluster's row. Its endpoints are under `.invalid`, which never resolves (RFC 6761). It has no client certificate and no
 * key, so it names no end date and nothing expires. The database wants a CA with the usual header and a fingerprint of 64 hex
 * digits: the body of this one says that it is no certificate, and the fingerprint is a constant that belongs to nothing.
 */
class DemoClusterRow : DemoCluster {
    override fun addedAt(now: Instant): TalosCluster = TalosCluster(
        id = ClusterId.DEMO,
        name = NAME,
        endpoints = DemoMachine.endpoints.map { "cp-${it.number}.demo.invalid" },
        nodes = DemoMachine.controlPlanes.map { it.address },
        caPem = CA_PEM,
        caFingerprint = CA_FINGERPRINT,
        identity = IdentitySummary(TalosRoles(setOf(TalosRole.OPERATOR)), notAfter = null, keyAlgorithm = KeyAlgorithm.UNKNOWN),
        addedAt = now,
    )

    internal companion object {
        const val NAME = "demo"

        private const val CA_PEM = "-----BEGIN CERTIFICATE-----\n" +
            "This is no certificate. The demo cluster of poctos has none.\n" +
            "-----END CERTIFICATE-----\n"

        /** Not computed from [CA_PEM], and no SHA-256 of anything: 64 hex digits that read "de30", for "demo". */
        val CA_FINGERPRINT = CaFingerprint("de30".repeat(16))
    }
}
