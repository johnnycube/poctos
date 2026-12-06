package io.github.johnnycube.poctos.app.security

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Runs on the minSdk, where overlays cannot be hidden, and on a current release, where they must be. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R, Build.VERSION_CODES.BAKLAVA])
class SecureWindowPolicyTest {
    private val application = ApplicationProvider.getApplicationContext<android.app.Application>()

    /** Normal permissions are granted at install on a device; Robolectric grants nothing by itself. */
    @Before
    fun grantInstallTimePermissions() {
        shadowOf(application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    private fun <T : Activity> launch(type: Class<T>): T = Robolectric.buildActivity(type).setup().get()

    private fun Window.isSecure(): Boolean = attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    /** The platform keeps the overlay switch in a hidden private flag; reflection is the only way to read it. */
    private fun Window.hidesOverlays(): Boolean {
        val type = WindowManager.LayoutParams::class.java
        val flag = type.getField("SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS").getInt(null)
        return type.getField("privateFlags").getInt(attributes) and flag != 0
    }

    @Test
    fun `the launcher activity is secure`() {
        assertTrue(launch(MainActivity::class.java).window.isSecure())
    }

    @Test
    fun `any activity is secure without doing anything itself`() {
        assertTrue(launch(ComponentActivity::class.java).window.isSecure())
    }

    @Test
    fun `overlays of other apps are hidden where the platform allows it`() {
        val window = launch(MainActivity::class.java).window
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertTrue(window.hidesOverlays())
        }
    }

    @Test
    fun `the manifest requests the permission to hide overlays`() {
        val info = application.packageManager.getPackageInfo(application.packageName, PackageManager.GET_PERMISSIONS)
        assertTrue(info.requestedPermissions.orEmpty().contains(Manifest.permission.HIDE_OVERLAY_WINDOWS))
    }
}
