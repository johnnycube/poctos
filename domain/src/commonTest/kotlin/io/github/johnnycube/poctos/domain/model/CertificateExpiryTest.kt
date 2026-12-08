package io.github.johnnycube.poctos.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class CertificateExpiryTest {
    private val now = Instant.parse("2026-12-08T12:00:00Z")

    @Test
    fun nothingBeforeTheWarningPeriod() {
        assertEquals(emptyList(), CertificateExpiry.notices(now + 31.days, now + 3650.days, now))
    }

    @Test
    fun aWarningInsideThePeriod() {
        assertEquals(
            listOf(CertificateNotice(CertificateKind.CLIENT, now + 30.days, expired = false)),
            CertificateExpiry.notices(now + 30.days, now + 3650.days, now),
        )
    }

    @Test
    fun aFailureOnceExpired() {
        assertEquals(
            listOf(CertificateNotice(CertificateKind.CLIENT, now - 1.seconds, expired = true)),
            CertificateExpiry.notices(now - 1.seconds, null, now),
        )
    }

    @Test
    fun theCaCountsTooAndAnExpiredOneComesFirst() {
        assertEquals(
            listOf(
                CertificateNotice(CertificateKind.CA, now - 2.days, expired = true),
                CertificateNotice(CertificateKind.CLIENT, now + 10.days, expired = false),
            ),
            CertificateExpiry.notices(now + 10.days, now - 2.days, now),
        )
    }

    @Test
    fun theLastSecondIsStillValid() {
        assertEquals(false, CertificateExpiry.notices(now, null, now).single().expired)
    }

    /** Each has its own period: both 30 days for now, so the CA's edge falls where the client's does. */
    @Test
    fun theCaHasItsOwnPeriod() {
        val period = CertificateExpiry.CaWarningPeriod
        assertEquals(CertificateKind.CA, CertificateExpiry.notices(null, now + period, now).single().kind)
        assertEquals(emptyList(), CertificateExpiry.notices(null, now + period + 1.seconds, now))
    }
}
