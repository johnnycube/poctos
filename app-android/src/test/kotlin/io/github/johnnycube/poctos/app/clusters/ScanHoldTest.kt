package io.github.johnnycube.poctos.app.clusters

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.lock.LockState
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.feature.clusters.ScanNotice
import io.github.johnnycube.poctos.feature.clusters.SourceResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What the app-scoped sources hold of a scan, and when they hand it over: the decoded text is a private key, handed on
 * once and only while the app is unlocked, and never kept. A lock ends the wait for the scanner; a code the scanner
 * posts at or after the lock (it decoded in the instant of the screen-off) must find nothing that would keep it. The
 * camera is asked at the tap, over the import screen. The same cases as pock8s's `ScanHoldTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = Application::class)
class ScanHoldTest {
    private val application = ApplicationProvider.getApplicationContext<Application>().also {
        shadowOf(it).grantPermissions(Manifest.permission.CAMERA)
        shadowOf(it.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
    }
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
    private val lock = MutableStateFlow<LockState>(LockState.Unlocked)
    private var askAgain = false
    private val sources = TalosconfigSources(application, lock, askAgain = { askAgain }).also { it.attach(controller.get()) }
    private val scope = CoroutineScope(Dispatchers.Main)
    private val key = QrDecoded.Text("context: lab\ncontexts:\n  lab:\n    key: LS0tLS1CRUdJTiBQUklWQVRFIEtFWS0tLS0t\n")

    init {
        controller.start().resume()
    }

    @After
    fun stop() = scope.cancel()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun scan(): Deferred<SourceResult> = scope.async { sources.scanQr() }.also { idle() }

    private fun scanner() = assertNotNull(shadowOf(controller.get()).nextStartedActivityForResult, "the scanner was not started")

    @Test
    fun `a scan is handed on once and then not held`() {
        val result = scan()
        val started = scanner()
        assertTrue(sources.scanWanted.value, "the scanner runs only while this is true")
        sources.deliverScan(key)
        shadowOf(controller.get()).receiveResult(started.intent, Activity.RESULT_OK, null)
        idle()
        assertEquals(SourceResult.Text(SecretValue(key.text)), result.getCompleted())
        assertFalse(sources.holdsScan)
        assertFalse(sources.scanWanted.value)
        sources.deliverScan(key)
        assertFalse(sources.holdsScan, "a delivery without a waiting scan was kept")
    }

    @Test
    fun `a lock while the scanner is open ends the wait and keeps nothing the scanner delivers late`() {
        val result = scan()
        scanner()
        lock.value = LockState.Locked()
        idle()
        assertEquals(SourceResult.Dropped, result.getCompleted())
        assertFalse(sources.scanWanted.value, "the scanner ends with the lock")
        sources.deliverScan(key)
        assertFalse(sources.holdsScan, "the decoded talosconfig stayed in the app-scoped sources")
    }

    /** The import's coroutine was cancelled (the import left): the scan is forgotten, and a late delivery kept nowhere. */
    @Test
    fun `a scan whose caller is gone keeps nothing the scanner delivers late`() {
        val result = scan()
        scanner()
        result.cancel()
        idle()
        assertFalse(sources.scanWanted.value)
        sources.deliverScan(key)
        assertFalse(sources.holdsScan)
    }

    /** Decoded in the instant of the lock: posted before it, run on the main thread after it (the breach planted). */
    @Test
    fun `a code delivered at the lock is dropped`() {
        val result = scan()
        val started = scanner()
        lock.value = LockState.Locked()
        sources.deliverScan(key)
        assertFalse(sources.holdsScan, "the scanner delivered to the locked app")
        shadowOf(controller.get()).receiveResult(started.intent, Activity.RESULT_OK, null)
        idle()
        assertEquals(SourceResult.Dropped, result.getCompleted())
    }

    /** The second check: kept while unlocked, then the lock came before the scanner's result. Nothing is handed on. */
    @Test
    fun `a code delivered before the lock is not handed to the locked app`() {
        val result = scan()
        val started = scanner()
        sources.deliverScan(key)
        assertTrue(sources.holdsScan)
        lock.value = LockState.Locked()
        shadowOf(controller.get()).receiveResult(started.intent, Activity.RESULT_OK, null)
        idle()
        assertEquals(SourceResult.Dropped, result.getCompleted())
        assertFalse(sources.holdsScan)
    }

    @Test
    fun `no scanner opens while the app is locked`() {
        lock.value = LockState.Locked()
        val result = scan()
        assertEquals(SourceResult.Dropped, result.getCompleted())
        assertNull(shadowOf(controller.get()).nextStartedActivityForResult)
        assertFalse(sources.scanWanted.value)
    }

    /** Android 11 and newer: one refusal, and Android asks again; the second, and it no longer asks. */
    @Test
    fun `the camera is asked at the tap, and a second refusal offers the settings`() {
        shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        val activity = controller.get()

        val first = scan()
        val asked = assertNotNull(shadowOf(activity).lastRequestedPermission, "no question at the tap")
        assertEquals(listOf(Manifest.permission.CAMERA), asked.requestedPermissions.toList())
        askAgain = true
        answer(granted = false)
        assertEquals(SourceResult.Refused(ScanNotice.CAMERA_DENIED), first.getCompleted())

        val second = scan()
        assertFalse(second.isCompleted, "answered before the question")
        assertTrue(shadowOf(activity).lastRequestedPermission !== asked, "not asked again")
        askAgain = false
        answer(granted = false)
        assertEquals(SourceResult.Refused(ScanNotice.CAMERA_SETTINGS), second.getCompleted())
        assertFalse(scannerStarted(), "a scanner opened without the camera")
    }

    /**
     * Allowed after a refusal, then revoked (or a one-time grant expired): Android asks again, and a dialog closed then
     * is not "Android no longer asks". The earlier refusal is forgotten when the camera is allowed.
     */
    @Test
    fun `a refusal before the camera was allowed is forgotten`() {
        shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        val first = scan()
        askAgain = true
        answer(granted = false)
        assertEquals(SourceResult.Refused(ScanNotice.CAMERA_DENIED), first.getCompleted())

        val allowed = scan()
        shadowOf(application).grantPermissions(Manifest.permission.CAMERA)
        answer(granted = true)
        val started = generateSequence { shadowOf(controller.get()).nextStartedActivityForResult }
            .first { it.intent.component?.className == QrScanActivity::class.java.name }
        shadowOf(controller.get()).receiveResult(started.intent, Activity.RESULT_CANCELED, null)
        idle()
        assertEquals(SourceResult.Nothing, allowed.getCompleted())

        shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        val again = scan()
        askAgain = false
        answer(granted = false)
        assertEquals(SourceResult.Nothing, again.getCompleted(), "a closed dialog read as a refusal for good")
    }

    /** The screen went off while the question showed: the answer opens no scanner over the locked app. */
    @Test
    fun `an answer to the camera after the lock opens no scanner`() {
        shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        val result = scan()
        assertNotNull(shadowOf(controller.get()).lastRequestedPermission)
        lock.value = LockState.Locked()
        shadowOf(application).grantPermissions(Manifest.permission.CAMERA)
        answer(granted = true)
        assertEquals(SourceResult.Dropped, result.getCompleted())
        assertFalse(scannerStarted(), "a scanner opened over the locked app")
    }

    /**
     * The import left while the question showed: the question keeps no wait, its late answer opens no scanner, and the
     * next question is asked and answered as usual.
     */
    @Test
    fun `a question whose caller is gone opens nothing when it is answered`() {
        shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        val first = scan()
        first.cancel()
        idle()
        shadowOf(application).grantPermissions(Manifest.permission.CAMERA)
        answer(granted = true)
        assertFalse(scannerStarted(), "a scanner opened for a caller that is gone")
        assertFalse(sources.scanWanted.value)

        shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        val second = scan()
        askAgain = true
        answer(granted = false)
        assertEquals(SourceResult.Refused(ScanNotice.CAMERA_DENIED), second.getCompleted())
    }

    @Test
    fun `without a camera nothing is asked`() {
        shadowOf(application.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, false)
        shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        assertEquals(SourceResult.Refused(ScanNotice.NO_CAMERA), scan().getCompleted())
        assertNull(shadowOf(controller.get()).lastRequestedPermission)
    }

    /** Robolectric starts the permission dialog as an activity too: look for the scanner among what was started. */
    private fun scannerStarted(): Boolean = generateSequence { shadowOf(controller.get()).nextStartedActivityForResult }
        .any { it.intent.component?.className == QrScanActivity::class.java.name }

    /**
     * The platform's answer to the permission dialog, through the activity's own result path: an answer handed straight
     * to `onRequestPermissionsResult` leaves the activity's request open, and Android then answers the next one empty.
     */
    private fun answer(granted: Boolean) {
        val request = generateSequence { shadowOf(controller.get()).nextStartedActivityForResult }
            .first { it.intent.action == "android.content.pm.action.REQUEST_PERMISSIONS" }
        val result = if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        val data = Intent()
            .putExtra("android.content.pm.extra.REQUEST_PERMISSIONS_NAMES", arrayOf(Manifest.permission.CAMERA))
            .putExtra("android.content.pm.extra.REQUEST_PERMISSIONS_RESULTS", intArrayOf(result))
        shadowOf(controller.get()).receiveResult(request.intent, Activity.RESULT_OK, data)
        idle()
    }
}
