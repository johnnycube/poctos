package io.github.johnnycube.poctos.app.clusters

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.util.Size
import android.view.WindowManager
import androidx.camera.core.AspectRatio
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The scanner's own decisions that need no camera: the size it asks for, and when it ends without one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class QrScanActivityTest {
    private val application = ApplicationProvider.getApplicationContext<Application>().also {
        // SecureWindowPolicy hides overlays for every window, the scanner's too; the manifest grants it at install.
        shadowOf(it).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    /** pock8s asks for no size and gets CameraX's 640x480: too few pixels a module for a version 30 code (QrDecodeTest). */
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
        shadowOf(application.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        val activity = Robolectric.buildActivity(QrScanActivity::class.java).create().get()
        assertTrue(activity.isFinishing)
        assertEquals(QrScanActivity.RESULT_CAMERA_DENIED, shadowOf(activity).resultCode)
        assertEquals(Activity.RESULT_FIRST_USER + 1, QrScanActivity.RESULT_CAMERA_DENIED)
    }

    /** Leaving the app or turning the screen off ends the scan: the scanner never stays over an app that locks. */
    @Test
    fun `it ends when it stops`() {
        shadowOf(application.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        shadowOf(application).grantPermissions(Manifest.permission.CAMERA)
        val controller = Robolectric.buildActivity(QrScanActivity::class.java).create().start().resume()
        assertFalse(controller.get().isFinishing)
        controller.pause().stop()
        assertTrue(controller.get().isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(controller.get()).resultCode)
    }

    @Test
    fun `its window is secure`() {
        shadowOf(application.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, false)
        val activity = Robolectric.buildActivity(QrScanActivity::class.java).create().get()
        assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }
}
