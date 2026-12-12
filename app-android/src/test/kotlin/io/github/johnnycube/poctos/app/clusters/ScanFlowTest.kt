package io.github.johnnycube.poctos.app.clusters

import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.feature.clusters.ScanNotice
import io.github.johnnycube.poctos.feature.clusters.SourceResult
import org.junit.Test
import kotlin.test.assertEquals

/**
 * The QR import's rules that need no platform: how a refusal of the camera is read, and what a scanned text must be.
 * The flow around the scanner, with the lock, is `ScanHoldTest`'s; the import's one pick at a time is
 * `AddClusterViewModelTest`'s.
 */
class ScanFlowTest {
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
