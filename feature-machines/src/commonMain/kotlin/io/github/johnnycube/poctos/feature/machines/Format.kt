package io.github.johnnycube.poctos.feature.machines

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Number formats of the machine screens, written out instead of `String.format`, which common code does not have.
 * Binary units, because that is how Linux and Talos report memory.
 */
internal object Format {
    private val units = listOf("B", "KiB", "MiB", "GiB", "TiB", "PiB")
    private const val STEP = 1024.0
    private const val NO_NUMBER = "–"

    /** `3.2 GiB`, `512 B`. One decimal from KiB up. */
    fun bytes(value: Long): String {
        if (value < STEP) return "$value B"
        var scaled = value.toDouble()
        var unit = 0
        while (scaled >= STEP && unit < units.lastIndex) {
            scaled /= STEP
            unit++
        }
        return "${decimals(scaled, 1)} ${units[unit]}"
    }

    private val decimalUnits = listOf("B", "kB", "MB", "GB", "TB", "PB")

    /**
     * A disk's size in decimal units, `512 GB`, `1.0 TB`, as `talosctl get disks` and the label on the disk say it. One
     * decimal from kB up.
     */
    fun diskSize(value: Long): String {
        if (value < 1000) return "$value B"
        var scaled = value.toDouble()
        var unit = 0
        while (scaled >= 1000 && unit < decimalUnits.lastIndex) {
            scaled /= 1000
            unit++
        }
        return "${decimals(scaled, 1)} ${decimalUnits[unit]}"
    }

    /** A load average with two decimals: `0.42`. */
    fun load(value: Double): String = decimals(value, 2)

    /** `37 %`, rounded. */
    fun percent(fraction: Double): String = if (fraction.isFinite()) "${(fraction * 100).roundToLong()} %" else NO_NUMBER

    /** [value] is a node's, which can send one that is no number: rounding that throws. */
    fun decimals(value: Double, places: Int): String {
        if (!value.isFinite()) return NO_NUMBER
        var factor = 1L
        repeat(places) { factor *= 10 }
        val scaled = (abs(value) * factor).roundToLong()
        val sign = if (value < 0 && scaled != 0L) "-" else ""
        val whole = scaled / factor
        val fraction = (scaled % factor).toString().padStart(places, '0')
        return if (places == 0) "$sign$whole" else "$sign$whole.$fraction"
    }

    /** etcd member ids as etcdctl prints them: lower-case hex. */
    fun memberId(id: ULong): String = id.toString(16)
}
