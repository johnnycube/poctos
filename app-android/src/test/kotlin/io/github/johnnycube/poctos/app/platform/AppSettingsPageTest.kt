package io.github.johnnycube.poctos.app.platform

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The page that allows a permission Android no longer asks for (the camera, the local network): the app's own details
 * page, with nothing else in the intent, started from the activity in front so it returns there. As pock8s's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = Application::class)
class AppSettingsPageTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(Dispatchers.Main)

    @After
    fun stop() = scope.cancel()

    @Test
    fun `the settings page is the app's own, with nothing else`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().start().resume().get()
        scope.launch { openAppSettings(application, activity) }
        shadowOf(Looper.getMainLooper()).idle()
        val intent = assertNotNull(shadowOf(activity).nextStartedActivity)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals(Uri.fromParts("package", application.packageName, null), intent.data)
        assertEquals(0, intent.flags, "no flag from an activity")
        assertNull(intent.extras)
        assertNull(intent.component)
        assertNull(intent.type)
        assertEquals(null, intent.categories)
    }

    /** Without an activity in front, the application starts it in a task of its own, as Android requires. */
    @Test
    fun `without an activity it opens in a new task`() {
        scope.launch { openAppSettings(application, null) }
        shadowOf(Looper.getMainLooper()).idle()
        val intent = assertNotNull(shadowOf(application).nextStartedActivity)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals(Uri.fromParts("package", application.packageName, null), intent.data)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        assertNull(intent.extras)
        assertNull(intent.component)
    }
}
