package io.github.johnnycube.poctos.app.lock

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
 * its first frame. A screen-off too short for the device to suspend is not seen and stays a race of a frame or so:
 * `PowerManager.isInteractive` is true at both ends, the screen-off broadcast is not sticky, and the screen's history
 * needs `PACKAGE_USAGE_STATS`.
 */
class LockTriggers(
    private val context: Context,
    private val signals: LockSignals,
    clocks: DeviceClocks = AndroidDeviceClocks,
) : DefaultLifecycleObserver {
    private val sleep = SleepWatch(clocks)

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) signals.lockNow()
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
