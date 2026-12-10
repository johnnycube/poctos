package io.github.johnnycube.poctos.app.lock

import android.os.SystemClock

/**
 * The two platform clocks whose difference is the time the device has spent in deep sleep since boot: [uptimeMillis]
 * stops while the device is suspended, [elapsedRealtimeMillis] does not. A port, so a test can let the device sleep.
 */
interface DeviceClocks {
    fun uptimeMillis(): Long

    fun elapsedRealtimeMillis(): Long
}

object AndroidDeviceClocks : DeviceClocks {
    override fun uptimeMillis(): Long = SystemClock.uptimeMillis()

    override fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()
}

/**
 * Tells whether the device suspended while the app was away. Android suspends only with the screen off, so a device
 * that slept had its screen turned off, which is a lock even when the app never heard of it: on Android 14 and newer a
 * backgrounded app is frozen soon after it is cached, and its screen-off broadcast waits until it returns, a frame or
 * more after its first draw. The difference of the two clocks grows only in a kernel suspend, so it has no false
 * positive; a screen-off while the device stayed awake is not seen: one too short for a suspend, or one while another
 * app holds a wakelock (music, navigation, a call, a hotspot, sometimes charging) and keeps the CPU awake for minutes.
 */
class SleepWatch(private val clocks: DeviceClocks) {
    private var sleptWhenAway: Long? = null

    /** The app left the screen. */
    fun markAway() {
        sleptWhenAway = sleptSinceBoot()
    }

    /** Whether the device slept since [markAway]. Consumes the mark: false without one, for example in a new process. */
    fun sleptSinceAway(): Boolean {
        val before = sleptWhenAway ?: return false
        sleptWhenAway = null
        return sleptSinceBoot() - before >= TOLERANCE_MILLIS
    }

    private fun sleptSinceBoot(): Long = clocks.elapsedRealtimeMillis() - clocks.uptimeMillis()

    companion object {
        /**
         * The two clocks are read one after the other, in whole milliseconds, so their difference moves by a few
         * milliseconds without a sleep, more if the thread is preempted between the reads. A device that sleeps after
         * a screen-off does so for far longer.
         */
        const val TOLERANCE_MILLIS = 100L
    }
}
