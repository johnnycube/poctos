package io.github.johnnycube.poctos.app

import android.Manifest
import android.app.Application
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertNull

/** The camera is asked for when the user chooses the QR code, never because the app started (P2-4). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class CameraAtStartTest {
    private val application = ApplicationProvider.getApplicationContext<Application>().also {
        shadowOf(it).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @Test
    fun `starting the app asks for no permission and opens no scanner`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertNull(shadowOf(activity).lastRequestedPermission, "a permission was requested at startup")
        assertNull(shadowOf(activity).nextStartedActivity, "an activity was started at startup")
    }
}
