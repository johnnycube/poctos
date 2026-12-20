package io.github.johnnycube.poctos.feature.machines

import kotlin.test.Test
import kotlin.test.assertEquals

class FormatTest {
    @Test
    fun bytesUseBinaryUnits() {
        assertEquals("512 B", Format.bytes(512))
        assertEquals("1.0 KiB", Format.bytes(1024))
        assertEquals("1.5 GiB", Format.bytes(1536L * 1024 * 1024))
        assertEquals("16.0 GiB", Format.bytes(16L * 1024 * 1024 * 1024))
    }

    @Test
    fun loadsAndPercentages() {
        assertEquals("0.42", Format.load(0.42))
        assertEquals("3.85", Format.load(3.849))
        assertEquals("0.05", Format.load(0.05))
        assertEquals("60 %", Format.percent(0.6))
    }

    /** A node can send any double; one that is no number cannot be rounded. */
    @Test
    fun aLoadThatIsNoNumberIsADash() {
        assertEquals("–", Format.load(Double.NaN))
        assertEquals("–", Format.load(Double.POSITIVE_INFINITY))
        assertEquals("–", Format.load(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun memberIdsAreHex() {
        assertEquals("1a2b3c00", Format.memberId(0x1a2b3c00u))
    }

    /** As `talosctl get disks` and the label: decimal units. */
    @Test
    fun diskSizesAreDecimal() {
        assertEquals("512.1 GB", Format.diskSize(512_110_190_592))
        assertEquals("1.0 TB", Format.diskSize(1_000_204_886_016))
        assertEquals("999 B", Format.diskSize(999))
    }
}
