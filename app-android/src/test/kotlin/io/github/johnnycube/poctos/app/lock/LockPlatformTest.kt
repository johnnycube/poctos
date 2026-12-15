package io.github.johnnycube.poctos.app.lock

import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.PowerManager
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class LockPlatformTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    private class RecordingSignals : LockSignals {
        val events = mutableListOf<String>()
        override var unlocked = true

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
        shadowOf(application.getSystemService(KeyguardManager::class.java)).setIsDeviceLocked(true)
        LockTriggers(application, signals).register(owner)
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        assertEquals(listOf("lock"), signals.events)
    }

    /**
     * Android 14 and newer freeze a cached app and hold its screen-off broadcast until it returns, after its first frame
     * (pock8s's freezer findings, 2026-12-10). A device that slept had its screen off: the lock comes in the return
     * itself, before the foreground, so nothing of a cluster is drawn first (pock8s's review, App lock 1).
     */
    @Test
    fun `a device that slept while the app was away locks it on return, before the foreground`() {
        val signals = RecordingSignals()
        val owner = Owner()
        val clocks = FakeDeviceClocks()
        LockTriggers(application, signals, clocks).register(owner)
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        clocks.awake(10.seconds)
        clocks.asleep(20.seconds)
        clocks.awake(2.seconds)
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        assertEquals(listOf("foreground", "background", "lock"), signals.events)
    }

    @Test
    fun `a device that stayed awake reports a plain return, and a sleep counts for one return only`() {
        val signals = RecordingSignals()
        val owner = Owner()
        val clocks = FakeDeviceClocks()
        LockTriggers(application, signals, clocks).register(owner)
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        clocks.awake(30.seconds)
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        assertEquals(listOf("foreground", "background", "foreground"), signals.events, "awake")
        clocks.asleep(1.seconds)
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        assertEquals(listOf("foreground", "background", "foreground", "background", "foreground"), signals.events, "slept before")
    }

    private fun screenOff() {
        application.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    /**
     * The held screen-off of a frozen app arrives after the return locked it, with the screen on again; another lock
     * would make the unlock that has just started discard itself. An unlocked app locks on every screen-off.
     */
    @Test
    fun `a screen-off that arrives with the screen on adds no lock to an app that is not unlocked`() {
        val signals = RecordingSignals()
        val screen = FakeScreen(on = true)
        LockTriggers(application, signals, FakeDeviceClocks(), screen).register(Owner())
        signals.unlocked = false
        screenOff()
        assertEquals(emptyList(), signals.events, "stale: the screen is on and the app is locked or unlocking")
        screen.on = false
        screenOff()
        assertEquals(listOf("lock"), signals.events, "the screen is off: lock, even when locked already")
    }

    /** The clipboard hears every screen-off first, inside the broadcast, before the lock begins (second device walk, S1). */
    @Test
    fun `a screen-off reaches the clipboard before the lock`() {
        val signals = RecordingSignals()
        LockTriggers(application, signals, FakeDeviceClocks(), FakeScreen(on = false), onScreenOff = { signals.events += "clipboard" })
            .register(Owner())
        screenOff()
        assertEquals(listOf("clipboard", "lock"), signals.events)
    }

    @Test
    fun `an unlocked app locks on every screen-off, whatever the screen says by then`() {
        val signals = RecordingSignals()
        val screen = FakeScreen(on = true)
        LockTriggers(application, signals, FakeDeviceClocks(), screen).register(Owner())
        screenOff()
        screen.on = false
        screenOff()
        assertEquals(listOf("lock", "lock"), signals.events)
    }

    /**
     * When the lock may ask for its prompt by itself (`AppLock`'s `canPrompt`): the screen on and the device unlocked. The
     * screen lit by the power key or a notification with the device's lock screen over poctos is not enough: the prompt
     * would come over or under that lock screen. Planted: the keyguard's half dropped.
     */
    @Test
    fun `a prompt needs the screen on and the device unlocked`() {
        val power = shadowOf(application.getSystemService(PowerManager::class.java))
        val keyguard = shadowOf(application.getSystemService(KeyguardManager::class.java))
        power.setIsInteractive(true)
        keyguard.setKeyguardLocked(false)
        assertTrue(screenOnAndDeviceUnlocked(application))

        keyguard.setKeyguardLocked(true)
        assertFalse(screenOnAndDeviceUnlocked(application), "the screen is on, the device still locked")

        power.setIsInteractive(false)
        assertFalse(screenOnAndDeviceUnlocked(application), "the screen is off, the device locked")

        keyguard.setKeyguardLocked(false)
        assertFalse(screenOnAndDeviceUnlocked(application), "the screen is off, the device not locked yet")
    }

    @Test
    fun `the monotonic time source counts time the device spends asleep`() {
        val mark = ElapsedRealtimeTimeSource.markNow()
        ShadowSystemClock.advanceBy(61.seconds.toJavaDuration())
        assertTrue(mark.elapsedNow() >= 61.seconds)
    }
}
