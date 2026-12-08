package io.github.johnnycube.poctos.app.lock

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.platform.ElapsedRealtimeTimeSource
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class LockPlatformTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    private class RecordingSignals : LockSignals {
        val events = mutableListOf<String>()

        override fun onBackground() {
            events += "background"
        }

        override fun onForeground() {
            events += "foreground"
        }

        override fun lockNow() {
            events += "lock"
        }
    }

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }

    @Test
    fun `background, foreground and screen off reach the lock`() {
        val signals = RecordingSignals()
        val owner = Owner()
        LockTriggers(application, signals).register(owner)
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        application.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf("foreground", "background", "lock"), signals.events)
    }

    @Test
    fun `a device locked while away locks the app on return`() {
        val signals = RecordingSignals()
        val owner = Owner()
        shadowOf(application.getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceLocked(true)
        LockTriggers(application, signals).register(owner)
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        assertEquals(listOf("lock"), signals.events)
    }

    @Test
    fun `the monotonic time source counts time the device spends asleep`() {
        val mark = ElapsedRealtimeTimeSource.markNow()
        ShadowSystemClock.advanceBy(61.seconds.toJavaDuration())
        assertTrue(mark.elapsedNow() >= 61.seconds)
    }
}
