package io.github.johnnycube.poctos.data.talos

import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.time.TimeSource

class TalosCertificateDatesTest {
    private val pki = TestPki()

    @Test
    fun theCaEndsWhenItsCertificateSays() {
        assertEquals(
            Instant.fromEpochMilliseconds(pki.ca.notAfter.time),
            TalosCertificateDates().notAfter(TestPki.pem(pki.ca)),
        )
    }

    @Test
    fun aTextThatIsNoCertificateHasNoDate() {
        assertNull(TalosCertificateDates().notAfter("-----BEGIN CERTIFICATE-----\nTEST\n-----END CERTIFICATE-----\n"))
        assertNull(TalosCertificateDates().notAfter(""))
    }

    /** During a CA rotation the bundle holds the old CA and the new one; the talosconfig works until the later ends. */
    @Test
    fun aBundleEndsWithItsLatestCertificate() {
        val now = java.time.Instant.now()
        val later = pki.client(notAfter = now.plus(400, ChronoUnit.DAYS)).second
        val sooner = pki.client(notAfter = now.plus(10, ChronoUnit.DAYS)).second
        assertEquals(
            Instant.fromEpochMilliseconds(later.notAfter.time),
            TalosCertificateDates().notAfter(TestPki.pem(sooner, pki.ca, later)),
        )
    }

    @Test
    fun linesBeforeThePemTextAreSkipped() {
        val pem = "# the cluster's CA\nnot base64 at all: \u0000\u00ff\n" + TestPki.pem(pki.ca)
        assertEquals(Instant.fromEpochMilliseconds(pki.ca.notAfter.time), TalosCertificateDates().notAfter(pem))
    }

    /** As large as an imported talosconfig may be: read at once, with the certificate after it still found. */
    @Test
    fun aLargeTextIsReadQuickly() {
        val filler = "x".repeat(127) + "\n"
        val pem = filler.repeat(256 * 1024 / filler.length) + TestPki.pem(pki.ca)
        val start = TimeSource.Monotonic.markNow()
        assertEquals(Instant.fromEpochMilliseconds(pki.ca.notAfter.time), TalosCertificateDates().notAfter(pem))
        assertNull(TalosCertificateDates().notAfter(filler.repeat(256 * 1024 / filler.length)))
        assertTrue(start.elapsedNow().inWholeMilliseconds < 2_000, "took ${start.elapsedNow()}")
    }
}
