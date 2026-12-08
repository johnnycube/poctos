package io.github.johnnycube.poctos.data.talos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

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
}
