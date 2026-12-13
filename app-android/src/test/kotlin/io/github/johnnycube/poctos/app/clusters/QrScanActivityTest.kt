package io.github.johnnycube.poctos.app.clusters

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import android.util.Size
import android.view.WindowManager
import androidx.camera.core.AspectRatio
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.PoctosApplication
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The scanner's own decisions that need no camera: the size it asks for, when it ends, and its window. On an
 * application that only hosts the scanner ([ScanHostApplication]), plus the real application where the lock decides;
 * the same shape as pock8s's `QrScanActivityTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = ScanHostApplication::class)
class QrScanActivityTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    private fun withCamera(granted: Boolean = true) {
        shadowOf(application.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        if (granted) {
            shadowOf(application).grantPermissions(Manifest.permission.CAMERA)
        } else {
            shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        }
    }

    /** CameraX's default 640x480 has too few pixels a module for a version 30 code (QrDecodeTest). */
    @Test
    fun `analysis asks for 1920x1080, else the closest larger size, else the closest smaller`() {
        val selector = QrScanActivity.analysisResolution()
        val strategy = selector.resolutionStrategy!!
        assertEquals(Size(1920, 1080), strategy.boundSize)
        assertEquals(ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER, strategy.fallbackRule)
        assertEquals(AspectRatio.RATIO_16_9, selector.aspectRatioStrategy.preferredAspectRatio)
    }

    @Test
    fun `without a camera it ends at once and says so`() {
        shadowOf(application.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, false)
        val activity = Robolectric.buildActivity(QrScanActivity::class.java).create().get()
        assertTrue(activity.isFinishing)
        assertEquals(QrScanActivity.RESULT_NO_CAMERA, shadowOf(activity).resultCode)
    }

    /** The import asks first; a permission taken back in between ends the scanner without opening the camera. */
    @Test
    fun `without the permission it ends at once and opens no camera`() {
        withCamera(granted = false)
        val activity = Robolectric.buildActivity(QrScanActivity::class.java).create().get()
        assertTrue(activity.isFinishing)
        assertEquals(QrScanActivity.RESULT_CAMERA_DENIED, shadowOf(activity).resultCode)
        assertEquals(Activity.RESULT_FIRST_USER + 1, QrScanActivity.RESULT_CAMERA_DENIED)
    }

    /** Leaving the app or turning the screen off ends the scan: the scanner never stays over an app that locks. */
    @Test
    fun `it ends when it stops`() {
        withCamera()
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).create().start().resume()
        assertFalse(controller.get().isFinishing)
        controller.pause().stop()
        assertTrue(controller.get().isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(controller.get()).resultCode)
    }

    /**
     * The minified check before 0.5.0 (MIN): with the scanner open, the system still listed poctos as a camera client
     * about 4 seconds after the power key. The camera went only with the activity's stop, through CameraX's lifecycle,
     * and Android may stop a finishing activity seconds after it finished, while the display sleeps. Now the camera is
     * released the moment the scanner ends, before Android pauses or stops it, and only once.
     */
    @Test
    fun `the camera is released the moment the import stops waiting, before the activity pauses`() {
        withCamera()
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).create().start().resume()
        var released = 0
        controller.get().releaseCamera = { released++ }
        (application as ScanHostApplication).scanWanted.value = false
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, released, "at the end of the scan")
        assertEquals(Lifecycle.State.RESUMED, controller.get().lifecycle.currentState, "Android has not paused it yet")

        controller.pause().stop().destroy()
        assertEquals(1, released, "once")
    }

    /**
     * The power key: Android pauses the scanner at once and may stop it later. The pause with the screen off ends the scan
     * and releases the camera; the stop that follows has nothing left to do.
     */
    @Test
    fun `the screen going off ends the scan and releases the camera at the pause`() {
        withCamera()
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).create().start().resume()
        var released = 0
        controller.get().releaseCamera = { released++ }
        @Suppress("DEPRECATION")
        shadowOf(application.getSystemService(PowerManager::class.java)).setIsInteractive(false)

        controller.pause()

        assertEquals(1, released)
        assertTrue(controller.get().isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(controller.get()).resultCode)
        controller.stop()
        assertEquals(1, released)
    }

    /** A pause with the screen on (a system dialog over it) keeps the scan and the camera. */
    @Test
    fun `a pause with the screen on keeps the scan`() {
        withCamera()
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).create().start().resume()
        var released = 0
        controller.get().releaseCamera = { released++ }
        controller.pause()
        assertFalse(controller.get().isFinishing)
        assertEquals(0, released)
        controller.resume()
        assertFalse(controller.get().isFinishing)
    }

    /** Home or another app: the stop ends the scan and releases the camera there, not only at the destroy. */
    @Test
    fun `the stop releases the camera`() {
        withCamera()
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).create().start().resume()
        var released = 0
        controller.get().releaseCamera = { released++ }
        controller.pause()
        assertEquals(0, released)
        controller.stop()
        assertEquals(1, released)
    }

    /** A rotation keeps it. */
    @Test
    fun `a configuration change does not end it`() {
        withCamera()
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).create().start().resume()
        controller.configurationChange()
        assertFalse(controller.get().isFinishing)
    }

    /** The app locked while it was open (the import stops waiting then): no camera over the lock screen. */
    @Test
    fun `it ends when the import stops waiting`() {
        withCamera()
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).create().start().resume()
        (application as ScanHostApplication).scanWanted.value = false
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(controller.get().isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(controller.get()).resultCode)
    }

    /**
     * No import waits: the app is locked, or Android restored the scanner after the process died (the gate). It ends
     * before it looks at anything else: with the camera allowed, refused or absent the answer is the same cancel, so the
     * camera never starts and the import is not told about a camera it did not ask for.
     */
    @Test
    fun `with no scan waiting it ends at once and opens no camera`() {
        (application as ScanHostApplication).scanWanted.value = false
        listOf({ withCamera() }, { withCamera(granted = false) }, {
            shadowOf(application.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, false)
        }).forEach { device ->
            device()
            val activity = Robolectric.buildActivity(QrScanActivity::class.java).create().get()
            assertTrue(activity.isFinishing)
            assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
        }
    }

    /** It sets the flag itself: the window shows a credential, whatever the application registers. */
    @Test
    fun `its window is secure`() {
        withCamera()
        val activity = Robolectric.buildActivity(QrScanActivity::class.java).create().start().resume().get()
        assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    /**
     * In the real application, which starts locked as after process death: the scanner Android restores finds no scan
     * waiting and ends, and its window is secure from the start.
     */
    @Test
    @Config(application = PoctosApplication::class)
    fun `in the locked app it ends at once, with a secure window`() {
        // SecureWindowPolicy hides overlays for every window; the manifest grants it at install.
        shadowOf(application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        withCamera()
        val activity = Robolectric.buildActivity(QrScanActivity::class.java).create().get()
        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
        assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }
}
