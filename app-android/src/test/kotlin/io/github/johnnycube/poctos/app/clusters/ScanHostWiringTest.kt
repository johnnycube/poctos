package io.github.johnnycube.poctos.app.clusters

import android.Manifest
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.PoctosApplication
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame

/**
 * The scanner reaches the import through the application ([QrScanHost]): what it asks and what it delivers must be the
 * graph's one `TalosconfigSources`, the object the import waits on. The app starts locked, as after process death, so
 * the delivered code is dropped there; what the sources do with a code is `ScanHoldTest`'s.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = PoctosApplication::class)
class ScanHostWiringTest {
    private val application = ApplicationProvider.getApplicationContext<PoctosApplication>().also {
        // SecureWindowPolicy hides overlays for every window; the manifest grants it at install.
        shadowOf(it).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @Test
    fun `the application hands the scanner's code to the import's sources`() {
        val host: QrScanHost = application
        val sources = application.graph.talosconfigSources
        assertSame(sources.scanWanted, host.scanWanted)
        assertFalse(host.scanWanted.value, "no import waits in a locked app")

        host.deliverScan(QrDecoded.Text("context: lab\n"))
        assertEquals(1, sources.deliveries)
        assertFalse(sources.holdsScan, "kept in the locked app")
    }
}
