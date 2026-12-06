package io.github.johnnycube.poctos.app.platform

import android.Manifest
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The platform side of Android 17's local network permission. Robolectric has no Android 17 yet, so the gate is tested
 * on Android 16 twice: as it is (nothing changes, nothing is asked) and with the API level the adapter reads set to 37.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AndroidLocalNetworkAccessTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `the app targets Android 17, so the gate applies there`() {
        assertTrue(application.applicationInfo.targetSdkVersion >= AndroidLocalNetworkAccess.ANDROID_17)
    }

    @Test
    fun `below Android 17 nothing is gated and nothing is asked`() = runTest {
        // Granted at install on a device; the app's window policy needs it for every activity.
        shadowOf(application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val activity = controller.get()
        val access = AndroidLocalNetworkAccess(application)
        access.attach(activity)
        controller.start().resume()

        assertEquals(LocalNetworkPermission.NOT_REQUIRED, access.permission())
        assertFalse(access.isOnLocalNetwork("192.168.10.100"))
        assertEquals(LocalNetworkPermission.NOT_REQUIRED, access.request())
        assertNull("no system dialog", shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun `on Android 17 the permission is asked for and LAN hosts are gated`() = runTest {
        val access = AndroidLocalNetworkAccess(application, sdkInt = AndroidLocalNetworkAccess.ANDROID_17)
        assertEquals(LocalNetworkPermission.NOT_ASKED, access.permission())
        assertTrue(access.isOnLocalNetwork("192.168.10.100"))
        assertTrue(access.isOnLocalNetwork("fd12:3456:789a::10"))
        assertTrue(access.isOnLocalNetwork("k3s.local"))
        assertFalse(access.isOnLocalNetwork("127.0.0.1"))
        assertFalse(access.isOnLocalNetwork("140.82.121.3"))
        assertFalse(access.isOnLocalNetwork("prod-eu-1.demo.poctos.invalid"))

        shadowOf(application).grantPermissions(AndroidLocalNetworkAccess.PERMISSION)
        assertEquals(LocalNetworkPermission.GRANTED, access.permission())
    }

    @Test
    fun `dont ask again is the rationale gone after a denial`() {
        assertEquals(LocalNetworkPermission.NOT_ASKED, localNetworkPermission(rationale = false, deniedBefore = false))
        assertEquals(LocalNetworkPermission.DENIED, localNetworkPermission(rationale = true, deniedBefore = false))
        assertEquals(LocalNetworkPermission.DENIED, localNetworkPermission(rationale = true, deniedBefore = true))
        assertEquals(LocalNetworkPermission.DENIED_PERMANENTLY, localNetworkPermission(rationale = false, deniedBefore = true))
    }
}
