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

    @Test
    fun memberIdsAreHex() {
        assertEquals("1a2b3c00", Format.memberId(0x1a2b3c00u))
    }
}
