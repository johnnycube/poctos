package io.github.johnnycube.poctos.app.clusters

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.Result
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import io.github.johnnycube.poctos.feature.clusters.ScanNotice
import io.github.johnnycube.poctos.feature.clusters.SourceResult
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.io.encoding.Base64
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The scanner's decoder on frames rendered here: ZXing's own encoder draws a talosconfig-shaped text at level L, as
 * `qrencode` does by default, into a luminance plane of the analysis size, the code filling 70 % of the short side, its
 * edges area-sampled and blurred by a pixel as a camera's optics would. The texts have the sizes measured on real
 * talosconfigs (poctos-0.5 design, 1.2) but random blobs instead of keys: no key is generated or committed.
 *
 * The phone is the proof (S7); this test shows why the scanner asks for 1920x1080, what it reads there, and holds the
 * decoder's bounds and its zeroing.
 */
class QrDecodeTest {
    @Test
    fun `one read-only context fits one code of version 29 to 36, and the largest code is version 40`() {
        assertEquals(29, version(talosconfigOf(ED25519)))
        assertEquals(32, version(talosconfigOf(P256)))
        assertTrue(version(talosconfigOf(REAL_ED25519_HIGH)) in 30..32)
        assertEquals(36, version(talosconfigOf(P384)))
        assertEquals(40, version(talosconfigOf(QR_MAX_BYTES)))
    }

    @Test
    fun `the analysis size reads the code of one read-only context`() {
        for (bytes in listOf(ED25519, P256, REAL_ED25519_HIGH)) {
            val text = talosconfigOf(bytes)
            val decoded = QrFrameDecoder().decode(frame(text, 1920, 1080), 1920, 1920, 1080)
            assertIs<QrDecoded.Text>(decoded, "$bytes bytes at 1920x1080")
            assertEquals(text, decoded.text)
        }
    }

    /**
     * A cluster made with Talos 1.15 has the larger keys: version 36, about 4.5 pixels a module at 70 %. These frames read
     * at some distances and not at others, for every size of code (this one not at 70 %, at 74 % and 78 % it does); a hand
     * that moves passes through them.
     */
    @Test
    fun `the analysis size reads the code of a context of Talos 1_15`() {
        val text = talosconfigOf(P384)
        for (fill in listOf(0.74, 0.78, 0.82)) {
            val decoded = QrFrameDecoder().decode(frame(text, 1920, 1080, fill = fill), 1920, 1920, 1080)
            assertEquals(text, assertIs<QrDecoded.Text>(decoded, "at $fill of the short side").text)
        }
    }

    /**
     * The largest code, version 40, has 185 modules with its quiet zone. At 70 % of 1080 pixels that is about 4 pixels a
     * module, and ZXing does not read it from these frames; filling 90 % (about 5.3) it does. One read-only context
     * is version 29 to 36, so this matters only for a talosconfig near the limit (the guide says to move closer).
     */
    @Test
    fun `the largest code needs to fill most of the frame`() {
        val text = talosconfigOf(QR_MAX_BYTES)
        assertNull(QrFrameDecoder().decode(frame(text, 1920, 1080), 1920, 1920, 1080), "read at 70 %")
        val decoded = QrFrameDecoder().decode(frame(text, 1920, 1080, fill = 0.9), 1920, 1920, 1080)
        assertEquals(text, assertIs<QrDecoded.Text>(decoded, "not read at 90 %").text)
    }

    @Test
    fun `720p still reads one read-only context`() {
        val text = talosconfigOf(P256)
        val decoded = QrFrameDecoder().decode(frame(text, 1280, 720), 1280, 1280, 720)
        assertEquals(text, assertIs<QrDecoded.Text>(decoded).text)
    }

    /** CameraX's default analysis size, which pock8s's scanner uses: about 2.3 pixels a module, too few. */
    @Test
    fun `the default 640x480 does not read the code of one context`() {
        val text = talosconfigOf(P256)
        assertNull(QrFrameDecoder().decode(frame(text, 640, 480), 640, 640, 480))
    }

    @Test
    fun `rows with padding are read without it`() {
        val text = talosconfigOf(ED25519)
        val decoded = QrFrameDecoder().decode(frame(text, 1920, 1080, rowStride = 2048), 2048, 1920, 1080)
        assertEquals(text, assertIs<QrDecoded.Text>(decoded).text)
    }

    @Test
    fun `the copy of the frame is zeroed after a decode and after a frame without a code`() {
        val decoder = QrFrameDecoder()
        assertIs<QrDecoded.Text>(decoder.decode(frame(talosconfigOf(ED25519), 1280, 720), 1280, 1280, 720))
        assertEquals(1280 * 720, decoder.luminance.size)
        assertTrue(decoder.luminance.all { it == 0.toByte() }, "the frame stayed in memory")
        val grey = ByteBuffer.wrap(ByteArray(1280 * 720) { 0x7f })
        assertNull(decoder.decode(grey, 1280, 1280, 720))
        assertTrue(decoder.luminance.all { it == 0.toByte() })
    }

    /** ZXing hands back the code's raw codewords and its byte segments: each a copy of the talosconfig, zeroed. */
    @Test
    fun `the byte copies a result carries are zeroed`() {
        val raw = "context: poctos".encodeToByteArray()
        val segment = "context: poctos".encodeToByteArray()
        val result = Result("context: poctos", raw, null, BarcodeFormat.QR_CODE).apply {
            putMetadata(ResultMetadataType.BYTE_SEGMENTS, listOf(segment))
        }
        QrFrameDecoder.wipe(result)
        assertTrue(raw.all { it == 0.toByte() })
        assertTrue(segment.all { it == 0.toByte() })
    }

    /**
     * The decoder calls the wipe (the breach the review planted removed it): what ZXing handed back, and its picture of
     * the frame, are zero when decode returns. ZXing's reader is wrapped to keep what it was given and returned.
     */
    @Test
    fun `the result's byte copies and the binarised frame are zeroed by the decoder`() {
        val reader = CapturingReader()
        val decoded = QrFrameDecoder(reader).decode(frame(talosconfigOf(ED25519), 1920, 1080), 1920, 1920, 1080)
        assertIs<QrDecoded.Text>(decoded)
        val result = assertNotNull(reader.result)
        assertTrue(assertNotNull(result.rawBytes).all { it == 0.toByte() }, "the raw codewords stayed")
        val segments = result.resultMetadata[ResultMetadataType.BYTE_SEGMENTS] as List<*>
        assertTrue(segments.isNotEmpty())
        segments.forEach { segment -> assertTrue((segment as ByteArray).all { it == 0.toByte() }, "a byte segment stayed") }
        assertBlank(assertNotNull(reader.bitmap).blackMatrix)
    }

    @Test
    fun `the binarised frame is cleared after a frame without a code too`() {
        val reader = CapturingReader()
        val noise = ByteBuffer.wrap(ByteArray(1280 * 720) { (it * 31 % 256).toByte() })
        assertNull(QrFrameDecoder(reader).decode(noise, 1280, 1280, 720))
        assertBlank(assertNotNull(reader.bitmap).blackMatrix)
    }

    /** The zeroing must not break the next frames: one decoder, different and equal codes. */
    @Test
    fun `one decoder reads a series of frames`() {
        val decoder = QrFrameDecoder()
        val texts = listOf("context: a\ncontexts: {}", "context: b\ncontexts: {}", "context: b\ncontexts: {}")
        for (text in texts) {
            assertEquals(text, assertIs<QrDecoded.Text>(decoder.decode(frame(text, 1920, 1080), 1920, 1920, 1080), text).text)
        }
        assertNull(decoder.decode(ByteBuffer.wrap(ByteArray(1920 * 1080) { 0x7f }), 1920, 1920, 1080))
        assertIs<QrDecoded.Text>(decoder.decode(frame(texts[0], 1920, 1080), 1920, 1920, 1080))
    }

    /** The size check counts UTF-8 bytes without encoding the text, which would leave one more copy of the key. */
    @Test
    fun `the size in UTF-8 is counted as an encoder counts it`() {
        listOf("", "context: poctos", "ä", "€", "😀", "aä€😀z".repeat(50)).forEach { text ->
            assertEquals(text.encodeToByteArray().size, QrFrameDecoder.utf8Size(text), text)
        }
    }

    @Test
    fun `a plane shorter than its rows is no frame`() {
        assertNull(QrFrameDecoder().decode(ByteBuffer.wrap(ByteArray(100)), 1280, 1280, 720))
    }

    /** Q140: one plain-text code. A code of a series is refused whatever it holds; ZXing marks it in the metadata. */
    @Test
    fun `a code of a series is refused`() {
        val part = Result("context: poctos", null, null, BarcodeFormat.QR_CODE).apply {
            putMetadata(ResultMetadataType.STRUCTURED_APPEND_SEQUENCE, 0x03)
            putMetadata(ResultMetadataType.STRUCTURED_APPEND_PARITY, 0x2a)
        }
        assertEquals(QrDecoded.PartOfSeries, QrFrameDecoder.classify(part))
        assertEquals(SourceResult.Refused(ScanNotice.TOO_LARGE), talosconfigFromScan(QrDecoded.PartOfSeries))
    }

    /** Digits fit 7,089 to a code; a talosconfig in one code is at most 2,953 bytes, so more is refused unread. */
    @Test
    fun `more than a single code of a talosconfig can hold is refused`() {
        val digits = "7".repeat(QR_MAX_BYTES + 1)
        assertEquals(QrDecoded.Oversized, QrFrameDecoder().decode(frame(digits, 1920, 1080, fill = 0.9), 1920, 1920, 1080))
        assertIs<QrDecoded.Text>(QrFrameDecoder.classify(Result("7".repeat(QR_MAX_BYTES), null, null, BarcodeFormat.QR_CODE)))
        // Multi-byte characters count as their UTF-8 bytes.
        assertEquals(QrDecoded.Oversized, QrFrameDecoder.classify(Result("ä".repeat(QR_MAX_BYTES / 2 + 1), null, null, BarcodeFormat.QR_CODE)))
    }

    @Test
    fun `the decoded text never shows in a log line`() {
        assertEquals("Text(15 chars)", QrDecoded.Text("context: poctos").toString())
    }

    /** A talosconfig is ASCII: one byte segment without an ECI header, as `qrencode` writes it. */
    private fun version(text: String): Int = Encoder.encode(text, ErrorCorrectionLevel.L).version.versionNumber

    /** A frame of [width]x[height] with the code of [text] in its middle, [fill] of the short side, on a light ground. */
    private fun frame(text: String, width: Int, height: Int, rowStride: Int = width, fill: Double = FILL): ByteBuffer {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
            EncodeHintType.MARGIN to 4,
        )
        val modules = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val side = (minOf(width, height) * fill).toInt()
        val scale = side.toDouble() / modules.width
        val left = (width - side) / 2
        val top = (height - side) / 2
        val sharp = FloatArray(width * height) { GROUND }
        for (y in 0 until side) {
            for (x in 0 until side) {
                // Area sampling: a pixel across a module edge is grey, as on a sensor.
                var dark = 0
                for (sy in 0 until SUB) {
                    for (sx in 0 until SUB) {
                        val mx = ((x + (sx + 0.5) / SUB) / scale).toInt().coerceAtMost(modules.width - 1)
                        val my = ((y + (sy + 0.5) / SUB) / scale).toInt().coerceAtMost(modules.height - 1)
                        if (modules[mx, my]) dark++
                    }
                }
                val share = dark.toFloat() / (SUB * SUB)
                sharp[(top + y) * width + left + x] = WHITE + (BLACK - WHITE) * share
            }
        }
        val plane = ByteArray(rowStride * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                // A one-pixel box blur for the lens and the focus.
                var sum = 0f
                var count = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx in 0 until width && ny in 0 until height) {
                            sum += sharp[ny * width + nx]
                            count++
                        }
                    }
                }
                plane[y * rowStride + x] = (sum / count).toInt().toByte()
            }
        }
        return ByteBuffer.wrap(plane, 0, rowStride * (height - 1) + width)
    }

    private companion object {
        /** Raw sizes measured on talosconfigs with one context, three endpoints and one node (design, 1.2). */
        const val ED25519 = 1611
        const val P256 = 1843

        /** Real Talos certificates carry a few more extensions: the upper end expected for one Ed25519 context. */
        const val REAL_ED25519_HIGH = 1900

        /**
         * The same context as `talosctl` v1.15.0-rc.0 writes it: since Talos 1.15 the CA, the certificate and the key are
         * ECDSA on P-384 (measured on a throwaway `talosctl gen config`, 15 December 2026).
         */
        const val P384 = 2341

        const val FILL = 0.7
        const val SUB = 3
        const val GROUND = 200f
        const val WHITE = 225f
        const val BLACK = 35f

        /** A talosconfig of exactly [bytes] bytes, shaped as `talosctl` writes one, with random blobs for CA, certificate and key. */
        fun talosconfigOf(bytes: Int): String {
            val random = Random(bytes)
            fun blob(length: Int) = Base64.encode(random.nextBytes(length)).take(length)
            val crt = blob(780)
            val key = blob(160)
            val head = "context: poctos\ncontexts:\n    poctos:\n        endpoints:\n            - 192.168.10.11\n" +
                "            - 192.168.10.12\n            - 192.168.10.13\n        nodes:\n            - 192.168.10.11\n        ca: "
            val tail = "\n        crt: $crt\n        key: $key\n"
            val ca = blob(bytes - head.length - tail.length)
            return (head + ca + tail).also { check(it.encodeToByteArray().size == bytes) }
        }
    }

    /** ZXing's own reader, keeping what it was given and what it returned, for the tests of the zeroing. */
    private class CapturingReader : (BinaryBitmap) -> Result {
        private val zxing = QrFrameDecoder.zxing()
        var bitmap: BinaryBitmap? = null
        var result: Result? = null

        override fun invoke(image: BinaryBitmap): Result {
            bitmap = image
            return zxing(image).also { result = it }
        }
    }

    private fun assertBlank(matrix: BitMatrix) {
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) assertFalse(matrix[x, y], "the binarised frame stayed at $x,$y")
        }
    }
}
