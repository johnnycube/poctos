package io.github.johnnycube.poctos.app.clusters

import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.feature.clusters.ScanNotice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The QR import around the scanner (P2-4): the camera is asked first, the scanner opens only while the app is unlocked,
 * and what it read reaches the import only while the app is unlocked, as a picked file does (`FilePickTest`).
 */
class ScanFlowTest {
    private val sessions = FakeClusterSessions()
    private val whileUnlocked = WhileUnlocked(sessions)
    private val text = SourceResult.Text(SecretValue("context: lab"))
    private var scans = 0
    private val delivered = mutableListOf<SourceResult>()

    private suspend fun scan(): SourceResult {
        scans++
        return text
    }

    private suspend fun lock() = LockApp(sessions, FakeCredentialVault(), TestWriteAuthority().window)()

    @Test
    fun `a code scanned while unlocked is delivered`() = runTest {
        readScan({ CameraAnswer.GRANTED }, ::scan, whileUnlocked) { delivered += it }
        assertEquals(1, scans)
        assertEquals(listOf<SourceResult>(text), delivered)
    }

    /** The scanner ends when the screen goes off; a code decoded in that instant waits for nothing and is dropped. */
    @Test
    fun `a code that arrives after the app locked behind the scanner is dropped`() = runTest {
        val scanner = CompletableDeferred<SourceResult>()
        launch { readScan({ CameraAnswer.GRANTED }, { scanner.await() }, whileUnlocked) { delivered += it } }
        runCurrent()
        lock()
        scanner.complete(text)
        runCurrent()
        assertTrue(delivered.isEmpty(), "a scan reached the locked app")
    }

    /** The screen can go off while the permission dialog shows: the camera never opens over the locked app. */
    @Test
    fun `an answer to the permission after the lock opens no scanner`() = runTest {
        val dialog = CompletableDeferred<CameraAnswer>()
        launch { readScan({ dialog.await() }, ::scan, whileUnlocked) { delivered += it } }
        runCurrent()
        lock()
        dialog.complete(CameraAnswer.GRANTED)
        runCurrent()
        assertEquals(0, scans)
        assertTrue(delivered.isEmpty())
    }

    @Test
    fun `a refused camera opens no scanner and says how it was refused`() = runTest {
        readScan({ CameraAnswer.DENIED }, ::scan, whileUnlocked) { delivered += it }
        readScan({ CameraAnswer.DENIED_FOR_GOOD }, ::scan, whileUnlocked) { delivered += it }
        readScan({ CameraAnswer.DISMISSED }, ::scan, whileUnlocked) { delivered += it }
        assertEquals(0, scans)
        assertEquals(
            listOf(SourceResult.Refused(ScanNotice.CAMERA_DENIED), SourceResult.Refused(ScanNotice.CAMERA_SETTINGS), SourceResult.Nothing),
            delivered,
        )
    }

    @Test
    fun `a refusal is not delivered to a locked app either`() = runTest {
        lock()
        readScan({ CameraAnswer.DENIED }, ::scan, whileUnlocked) { delivered += it }
        assertTrue(delivered.isEmpty())
    }

    /** Android 11 and newer: one refusal, and Android asks again; the second, and it no longer asks. */
    @Test
    fun `a camera refused twice is refused for good`() {
        assertEquals(CameraAnswer.GRANTED, cameraAnswer(granted = true, rationale = false, deniedBefore = false))
        // The first refusal: the rationale turns true.
        assertEquals(CameraAnswer.DENIED, cameraAnswer(granted = false, rationale = true, deniedBefore = true))
        // The second: the rationale is false again, after one was seen.
        assertEquals(CameraAnswer.DENIED_FOR_GOOD, cameraAnswer(granted = false, rationale = false, deniedBefore = true))
        // Closed without an answer, never refused before.
        assertEquals(CameraAnswer.DISMISSED, cameraAnswer(granted = false, rationale = false, deniedBefore = false))
    }

    /** A scanned text follows the rules of a paste; what breaks them is no talosconfig, and is never quoted. */
    @Test
    fun `scanned text follows the rules of a paste`() {
        assertEquals(SourceResult.Text(SecretValue("context: lab\n")), talosconfigFromScan(QrDecoded.Text("context: lab\n")))
        assertEquals(SourceResult.Refused(ScanNotice.NOT_A_TALOSCONFIG), talosconfigFromScan(QrDecoded.Text("\u001f\u008b\u0008binary")))
        assertEquals(SourceResult.Refused(ScanNotice.NOT_A_TALOSCONFIG), talosconfigFromScan(QrDecoded.Oversized))
        assertEquals(SourceResult.Refused(ScanNotice.TOO_LARGE), talosconfigFromScan(QrDecoded.PartOfSeries))
    }
}
