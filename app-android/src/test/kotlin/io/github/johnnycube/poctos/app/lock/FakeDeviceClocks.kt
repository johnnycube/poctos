package io.github.johnnycube.poctos.app.lock

import kotlin.time.Duration

/** The device's two clocks for a test: [awake] moves both, [asleep] only the one that counts deep sleep. */
class FakeDeviceClocks : DeviceClocks {
    private var uptime = 1_000L
    private var elapsed = 1_000L

    fun awake(time: Duration) {
        uptime += time.inWholeMilliseconds
        elapsed += time.inWholeMilliseconds
    }

    fun asleep(time: Duration) {
        elapsed += time.inWholeMilliseconds
    }

    override fun uptimeMillis(): Long = uptime

    override fun elapsedRealtimeMillis(): Long = elapsed
}
