package io.github.johnnycube.poctos.app.platform

import android.os.SystemClock
import kotlin.time.AbstractLongTimeSource
import kotlin.time.DurationUnit

/**
 * The domain's monotonic `TimeSource` on Android: `elapsedRealtimeNanos` keeps counting while the device sleeps, unlike
 * `System.nanoTime` behind `TimeSource.Monotonic`. A phone left in a pocket for an hour must count that hour for the
 * background lock, write windows, re-auth proofs and session idle timeouts; and the user's wall clock never moves it.
 */
object ElapsedRealtimeTimeSource : AbstractLongTimeSource(DurationUnit.NANOSECONDS) {
    override fun read(): Long = SystemClock.elapsedRealtimeNanos()
}
