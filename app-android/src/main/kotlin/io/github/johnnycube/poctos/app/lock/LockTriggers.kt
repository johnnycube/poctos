package io.github.johnnycube.poctos.app.lock

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * Feeds the platform's lock events into [LockSignals]: the process going to the background and coming back
 * (`ProcessLifecycleOwner`, which ignores configuration changes), the screen turning off, and a device that is locked
 * when the app comes back (for example locked remotely while the screen stayed on). Registered once from
 * `Application.onCreate`.
 *
 * On Android 14 and newer a cached app is frozen about 10 seconds after it is cached, and its screen-off broadcast is
 * held until it returns; it then arrived a frame after the app's first draw (pock8s's freezer findings, 2026-12-10).
 * So a return also locks when the device slept while the app was away ([SleepWatch]): a sleep means the screen was
 * off. Both checks run in `ProcessLifecycleOwner`'s ON_START, which comes in the first activity's `onStart`, before
 * its first frame.
 *
 * A screen-off while the device stayed awake is not seen there and stays a race of a frame or so: a screen-off too
 * short for a suspend, or one while another app holds a wakelock (music, navigation, a call, a hotspot, sometimes
 * charging), which keeps the CPU awake for minutes while the freezer still holds the broadcast. No permission-free
 * API closes it: `PowerManager.isInteractive` is true at both ends, the screen-off broadcast is not sticky, and the
 * screen's history needs `PACKAGE_USAGE_STATS`.
 *
 * The held broadcast arrives after the return, 100 to 390 ms later in the findings, with the screen on again. If the
 * return has locked already, it is stale: locking again would bump the lock's epoch and close the prompt that has just
 * opened. So a screen-off that arrives while the screen is on ([ScreenState]) and the app is not unlocked adds no lock.
 * An unlocked app always locks on a screen-off, whatever the screen says by then.
 */
class LockTriggers(
    private val context: Context,
    private val signals: LockSignals,
    clocks: DeviceClocks = AndroidDeviceClocks,
    private val screen: ScreenState = AndroidScreenState(context),
    /** Told first of every screen-off, inside the broadcast, while the system still holds the device awake for it. */
    private val onScreenOff: () -> Unit = {},
) : DefaultLifecycleObserver {
    private val sleep = SleepWatch(clocks)

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_SCREEN_OFF) return
            onScreenOff()
            if (!signals.unlocked && screen.isInteractive()) return
            signals.lockNow()
        }
    }

    fun register(lifecycleOwner: LifecycleOwner = ProcessLifecycleOwner.get()) {
        lifecycleOwner.lifecycle.addObserver(this)
        // A protected system broadcast: no other app can send it, so the receiver needs no export.
        context.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onStart(owner: LifecycleOwner) {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val slept = sleep.sleptSinceAway()
        if (keyguard?.isDeviceLocked == true || slept) signals.lockNow() else signals.onForeground()
    }

    override fun onStop(owner: LifecycleOwner) {
        sleep.markAway()
        signals.onBackground()
    }
}

/** The screen is on and the device's own lock screen is not showing: a prompt now is one the user sees (pock8s's). */
fun screenOnAndDeviceUnlocked(context: Context): Boolean {
    val power = context.getSystemService(PowerManager::class.java)
    val keyguard = context.getSystemService(KeyguardManager::class.java)
    return power?.isInteractive != false && keyguard?.isKeyguardLocked != true
}

/** Whether the screen is on now. A port, so a test can turn the screen on and off. */
fun interface ScreenState {
    fun isInteractive(): Boolean
}

/** Unknown counts as off, so a screen-off is never skipped for want of an answer. */
class AndroidScreenState(private val context: Context) : ScreenState {
    override fun isInteractive(): Boolean = context.getSystemService(PowerManager::class.java)?.isInteractive == true
}
