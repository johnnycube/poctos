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

    /** Q62: the CA warns from 90 days on, the client certificate from 30. */
    @Test
    fun theCaWarnsFromNinetyDaysTheClientFromThirty() {
        assertEquals(30.days, CertificateExpiry.WarningPeriod)
        assertEquals(90.days, CertificateExpiry.CaWarningPeriod)
        assertEquals(
            listOf(CertificateNotice(CertificateKind.CA, now + 90.days, expired = false)),
            CertificateExpiry.notices(now + 90.days, now + 90.days, now),
        )
        assertEquals(emptyList(), CertificateExpiry.notices(now + 31.days, now + 90.days + 1.seconds, now))
        assertEquals(
            listOf(
                CertificateNotice(CertificateKind.CLIENT, now + 30.days, expired = false),
                CertificateNotice(CertificateKind.CA, now + 60.days, expired = false),
            ),
            CertificateExpiry.notices(now + 30.days, now + 60.days, now),
        )
    }
}
