package io.github.johnnycube.poctos.data.talos

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.time.temporal.ChronoUnit
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.time.TimeSource

class TalosCertificateDatesTest {
    private val pki = TestPki()
    private val dates = TalosCertificateDates()

    @Test
    fun theCaEndsWhenItsCertificateSays() = runBlocking<Unit> {
        assertEquals(
            Instant.fromEpochMilliseconds(pki.ca.notAfter.time),
            dates.notAfter(TestPki.pem(pki.ca)),
        )
    }

    @Test
    fun aTextThatIsNoCertificateHasNoDate() = runBlocking<Unit> {
        assertNull(dates.notAfter("-----BEGIN CERTIFICATE-----\nTEST\n-----END CERTIFICATE-----\n"))
        assertNull(dates.notAfter(""))
    }

    /** During a CA rotation the bundle holds the old CA and the new one; the talosconfig works until the later ends. */
    @Test
    fun aBundleEndsWithItsLatestCertificate() = runBlocking<Unit> {
        val now = java.time.Instant.now()
        val later = pki.client(notAfter = now.plus(400, ChronoUnit.DAYS)).second
        val sooner = pki.client(notAfter = now.plus(10, ChronoUnit.DAYS)).second
        assertEquals(
            Instant.fromEpochMilliseconds(later.notAfter.time),
            dates.notAfter(TestPki.pem(sooner, pki.ca, later)),
        )
    }

    @Test
    fun linesBeforeThePemTextAreSkipped() = runBlocking<Unit> {
        val pem = "# the cluster's CA\nnot base64 at all: \u0000\u00ff\n" + TestPki.pem(pki.ca)
        assertEquals(Instant.fromEpochMilliseconds(pki.ca.notAfter.time), dates.notAfter(pem))
    }

    /** As large as an imported talosconfig may be: read at once, with the certificate after it still found. */
    @Test
    fun aLargeTextIsReadQuickly() = runBlocking<Unit> {
        val filler = "x".repeat(127) + "\n"
        val pem = filler.repeat(256 * 1024 / filler.length) + TestPki.pem(pki.ca)
        val start = TimeSource.Monotonic.markNow()
        assertEquals(Instant.fromEpochMilliseconds(pki.ca.notAfter.time), dates.notAfter(pem))
        assertNull(dates.notAfter(filler.repeat(256 * 1024 / filler.length)))
        assertTrue(start.elapsedNow().inWholeMilliseconds < 2_000, "took ${start.elapsedNow()}")
    }

    /** Parsed on the dispatcher it is given, never on the caller's thread, and once per text. */
    @Test
    fun aTextIsParsedOnceOffTheCallersThread() = runBlocking<Unit> {
        val computation = CountingDispatcher()
        val counting = TalosCertificateDates(computation)
        val pem = TestPki.pem(pki.ca)
        assertEquals(counting.notAfter(pem), counting.notAfter(pem))
        assertEquals(1, computation.dispatched)
    }

    private class CountingDispatcher : CoroutineDispatcher() {
        var dispatched = 0

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatched++
            Dispatchers.Default.dispatch(context, block)
        }
    }
}
