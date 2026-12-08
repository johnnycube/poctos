package io.github.johnnycube.poctos.domain.usecase.cluster

import io.github.johnnycube.poctos.domain.model.CertificateKind
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.testing.FakeCertificateDates
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

class CheckCertificatesTest {
    private val cluster = Fixtures.cluster()
    private val notAfter = cluster.identity.notAfter!!

    @Test
    fun aFixedClockDecides() = runTest {
        val dates = FakeCertificateDates()
        assertEquals(emptyList(), CheckCertificates(dates, TestTime(notAfter - 31.days))(cluster))
        assertEquals(
            listOf(CertificateNotice(CertificateKind.CLIENT, notAfter, expired = false)),
            CheckCertificates(dates, TestTime(notAfter - 29.days))(cluster),
        )
        assertEquals(
            listOf(CertificateNotice(CertificateKind.CLIENT, notAfter, expired = true)),
            CheckCertificates(dates, TestTime(notAfter + 1.days))(cluster),
        )
    }

    @Test
    fun theCaIsReadFromItsPem() = runTest {
        val caNotAfter = Instant.parse("2027-01-01T00:00:00Z")
        val dates = FakeCertificateDates(mapOf(cluster.caPem to caNotAfter))
        assertEquals(
            listOf(CertificateNotice(CertificateKind.CA, caNotAfter, expired = false)),
            CheckCertificates(dates, TestTime(Instant.parse("2026-12-20T00:00:00Z")))(cluster),
        )
    }
}

class LoadCertificateNoticesTest {
    private val cluster = Fixtures.cluster()

    @Test
    fun aClusterByItsId() = runTest {
        val check = CheckCertificates(FakeCertificateDates(), TestTime(cluster.identity.notAfter!! + 1.days))
        assertEquals(1, LoadCertificateNotices(FakeClusterRepository(listOf(cluster)), check)(cluster.id).size)
        assertEquals(emptyList(), LoadCertificateNotices(FakeClusterRepository(), check)(ClusterId("gone")))
    }
}
