package io.github.johnnycube.poctos.app.clusters

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.domain.model.SecretValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * What the app-scoped sources hold of a scan: the decoded text is a private key, handed on once and never kept. A lock
 * cancels the wait for the scanner; a result the scanner posts after that (it decoded in the instant of the screen-off)
 * must find nothing that would keep it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class ScanHoldTest {
    private val application = ApplicationProvider.getApplicationContext<Application>().also {
        shadowOf(it).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS, Manifest.permission.CAMERA)
        shadowOf(it.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
    }
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
    private val sources = TalosconfigSources(application).also { it.attach(controller.get()) }
    private val scope = CoroutineScope(Dispatchers.Main)
    private val key = QrDecoded.Text("context: lab\ncontexts:\n  lab:\n    key: LS0tLS1CRUdJTiBQUklWQVRFIEtFWS0tLS0t\n")

    init {
        controller.start().resume()
    }

    @After
    fun stop() = scope.cancel()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `a scan the lock cancelled keeps nothing the scanner delivers late`() {
        val job = scope.launch { sources.scan() }
        idle()
        assertNotNull(shadowOf(controller.get()).nextStartedActivityForResult, "the scanner was not started")
        job.cancel()
        idle()
        sources.deliverScan(key)
        assertFalse(sources.holdsScan, "the decoded talosconfig stayed in the app-scoped sources")
    }

    @Test
    fun `a scan is handed on once and then not held`() {
        val result = scope.async { sources.scan() }
        idle()
        val started = shadowOf(controller.get()).nextStartedActivityForResult
        sources.deliverScan(key)
        shadowOf(controller.get()).receiveResult(started.intent, Activity.RESULT_OK, null)
        idle()
        assertTrue(result.isCompleted)
        assertEquals(SourceResult.Text(SecretValue(key.text)), result.getCompleted())
        assertFalse(sources.holdsScan)
        sources.deliverScan(key)
        assertFalse(sources.holdsScan, "a delivery without a waiting scan was kept")
    }

    /** L6: a second tap while the camera is asked or the scanner is open starts nothing. */
    @Test
    fun `a second tap while a scan runs starts nothing`() = runTest {
        val running = CompletableDeferred<Unit>()
        var runs = 0
        assertTrue(sources.scans.start(this) { runs++; running.await() })
        assertFalse(sources.scans.start(this) { runs++ })
        runCurrent()
        assertEquals(1, runs)
        running.complete(Unit)
        runCurrent()
        assertTrue(sources.scans.start(this) { runs++ })
        runCurrent()
        assertEquals(2, runs)
    }
}
