package io.github.johnnycube.poctos.app

import android.Manifest
import android.app.Application
import android.content.pm.ActivityInfo
import android.content.pm.FeatureInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.clusters.QrScanActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The components and permissions of the merged manifest, as Android reads them. `verifyReleaseManifest` holds the release
 * manifest to the same allow-list of exported components; this test also runs on debug, and says what the scanner is.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class ManifestTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Suppress("DEPRECATION")
    private val info = context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS or PackageManager.GET_SERVICES or
            PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS or PackageManager.GET_CONFIGURATIONS,
    )

    @Test
    fun `the launcher is the only exported activity of the app`() {
        val exported = info.activities.orEmpty().filter { it.exported && it.name.startsWith("io.github.johnnycube.poctos") }
        assertEquals(listOf(MainActivity::class.java.name), exported.map { it.name })
        val ours = listOf(info.services, info.receivers, info.providers).flatMap { it.orEmpty().toList() }
            .filter { it.name.startsWith("io.github.johnnycube.poctos") && it.exported }
        assertTrue(ours.isEmpty(), "exported: ${ours.map { it.name }}")
    }

    /** Started by the import only, out of the recents and out of other apps' tasks. */
    @Test
    fun `the QR scanner is not exported, not in the recents and in no other task`() {
        val scanner = info.activities.orEmpty().single { it.name == QrScanActivity::class.java.name }
        assertEquals(false, scanner.exported)
        assertTrue(scanner.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        assertEquals("", scanner.taskAffinity.orEmpty())
    }

    /** TalkBack says the name of a window as it opens: without one it would say the app's, as if nothing had opened. */
    @Test
    fun `the QR scanner's window has a name`() {
        val scanner = info.activities.orEmpty().single { it.name == QrScanActivity::class.java.name }
        assertEquals("Scan a QR code", scanner.loadLabel(context.packageManager).toString())
    }

    /** The camera, for the QR code only, and optional: a device without one installs the app and imports a file. */
    @Test
    fun `the camera is asked for and no camera feature is required`() {
        assertTrue(Manifest.permission.CAMERA in info.requestedPermissions.orEmpty())
        val camera = info.reqFeatures.orEmpty().filter { it.name?.startsWith("android.hardware.camera") == true }
        assertEquals(
            setOf("android.hardware.camera", "android.hardware.camera.autofocus", "android.hardware.camera.any"),
            camera.map { it.name }.toSet(),
        )
        assertTrue(camera.all { it.flags and FeatureInfo.FLAG_REQUIRED == 0 }, "a camera feature is required")
    }
}
