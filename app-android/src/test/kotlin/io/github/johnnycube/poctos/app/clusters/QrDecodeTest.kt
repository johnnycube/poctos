package io.github.johnnycube.poctos.app.clusters

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.NotFoundException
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
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
     * How many of twenty frames are read: two payloads of each size, each at ten distances, filling 60 to 96 % of the short
     * side. First by the first pass alone, then with the second. The version 36 code is the one of a cluster made with Talos
     * 1.15, version 40 the largest there is. Where a size is missed depends on how its modules fall on the pixels, so one
     * distance says nothing; a hand that moves closer passes through many. The numbers are ZXing's on these drawn frames, exact,
     * so that a change of either shows, and no promise for a phone: much more noise and tilt (10 and 8) reads none.
     */
    @Test
    fun `the second pass reads most of what the first one misses`() {
        val conditions = listOf("straight" to (0.0 to 0.0), "tilted, noisy" to (4.0 to 6.0))
        val rates = conditions.flatMap { (name, condition) ->
            listOf(ED25519, REAL_ED25519_HIGH, P384, QR_MAX_BYTES).map { bytes ->
                var first = 0
                var both = 0
                for (seed in 1..2) {
                    val text = talosconfigOf(bytes, seed)
                    for (percent in 60..96 step 4) {
                        val frame = frame(text, 1920, 1080, fill = percent / 100.0, tilt = condition.first, noise = condition.second)
                        if (reads(text, frame) { true }) first++
                        if (reads(text, frame) { false }) both++
                    }
                }
                "$name, version ${version(talosconfigOf(bytes))}: $first, then $both of 20"
            }
        }
        assertEquals(RATES, rates.joinToString("\n"))
    }

    /** Whether the frame gives exactly [text]; a wrong text is a failure, not a miss. */
    private fun reads(text: String, frame: ByteBuffer, ended: () -> Boolean): Boolean {
        val decoded = QrFrameDecoder().decode(frame, 1920, 1920, 1080, ended) ?: return false
        assertEquals(text, assertIs<QrDecoded.Text>(decoded).text)
        return true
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

    /**
     * The second pass holds the same secrets as the first: its picture, its binarised copy and what ZXing handed back are
     * zero when decode returns, whether it read the code, found none, or ZXing failed in a way nobody expects.
     */
    @Test
    fun `the second pass leaves nothing either`() {
        val text = talosconfigOf(ED25519)
        val reader = CapturingReader(failFirst = true)
        val decoder = QrFrameDecoder(reader)
        assertEquals(text, assertIs<QrDecoded.Text>(decoder.decode(frame(text, 1920, 1080), 1920, 1920, 1080)).text)
        assertEquals(2, reader.bitmaps.size)
        assertEquals(2160 to 2160, reader.bitmaps[1].width to reader.bitmaps[1].height)
        reader.bitmaps.forEach { assertBlank(it.blackMatrix) }
        val result = assertNotNull(reader.result)
        assertTrue(assertNotNull(result.rawBytes).all { it == 0.toByte() }, "the raw codewords stayed")
        val segments = result.resultMetadata[ResultMetadataType.BYTE_SEGMENTS] as List<*>
        assertTrue(segments.all { segment -> (segment as ByteArray).all { it == 0.toByte() } }, "a byte segment stayed")
        assertEquals(2160 * 2160, decoder.enlarged.size)
        assertClean(decoder)

        val noise = ByteBuffer.wrap(ByteArray(1280 * 720) { (it * 31 % 256).toByte() })
        assertNull(decoder.decode(noise, 1280, 1280, 720))
        assertEquals(1440 * 1440, decoder.enlarged.size)
        assertClean(decoder)

        val seen = mutableListOf<BitMatrix>()
        val broken = QrFrameDecoder {
            seen += it.blackMatrix
            if (seen.size == 1) throw NotFoundException.getNotFoundInstance() else throw IllegalStateException()
        }
        assertFailsWith<IllegalStateException> { broken.decode(frame(text, 1920, 1080), 1920, 1920, 1080) }
        assertEquals(2, seen.size)
        seen.forEach { assertBlank(it) }
        assertClean(broken)
    }

    /** Nobody waits any more: the first pass is all a frame in work still gets, however the second would end. */
    @Test
    fun `an ended scan gets no second pass`() {
        val reader = CapturingReader(failFirst = true)
        val decoder = QrFrameDecoder(reader)
        val frame = frame(talosconfigOf(ED25519), 1920, 1080)
        assertNull(decoder.decode(frame, 1920, 1920, 1080) { true })
        assertEquals(1, reader.bitmaps.size)
        assertEquals(0, decoder.enlarged.size)
        assertClean(decoder)

        // It ends while the picture is being enlarged.
        var asked = 0
        val late = QrFrameDecoder(CapturingReader(failFirst = true))
        assertNull(late.decode(frame, 1920, 1920, 1080) { ++asked > 1 })
        assertEquals(2, asked)
        assertClean(late)
    }

    /** A phone whose closest size is larger than 1920x1080 gets one pass: pixels enough, and no picture four times that. */
    @Test
    fun `a large frame is not enlarged`() {
        val reader = CapturingReader()
        val decoder = QrFrameDecoder(reader)
        assertNull(decoder.decode(ByteBuffer.wrap(ByteArray(2560 * 1441) { 0x7f }), 2560, 2560, 1441))
        assertEquals(1, reader.bitmaps.size)
        assertEquals(0, decoder.enlarged.size)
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

    /**
     * A frame of [width]x[height] with the code of [text] in its middle, [fill] of the short side, on a light ground.
     * [tilt] turns the phone that many degrees, and leans it so that the code's far edge is that many percent smaller than
     * its middle; [noise] is the standard deviation of the sensor's noise, in grey levels of 255.
     */
    private fun frame(
        text: String,
        width: Int,
        height: Int,
        rowStride: Int = width,
        fill: Double = FILL,
        tilt: Double = 0.0,
        noise: Double = 0.0,
    ): ByteBuffer {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
            EncodeHintType.MARGIN to 4,
        )
        val modules = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val side = (minOf(width, height) * fill).toInt()
        val scale = side.toDouble() / modules.width
        val left = (width - side) / 2
        val top = (height - side) / 2
        val cos = cos(Math.toRadians(tilt))
        val sin = sin(Math.toRadians(tilt))
        val lean = 2 * tilt / 100 / side
        val sharp = FloatArray(width * height) { GROUND }
        for (y in maxOf(0, top - side / 4) until minOf(height, top + side + side / 4)) {
            for (x in maxOf(0, left - side / 4) until minOf(width, left + side + side / 4)) {
                // Area sampling: a pixel across a module edge is grey, as on a sensor.
                var dark = 0
                var paper = 0
                for (sy in 0 until SUB) {
                    for (sx in 0 until SUB) {
                        val dx = x - left + (sx + 0.5) / SUB - side / 2.0
                        val dy = y - top + (sy + 0.5) / SUB - side / 2.0
                        val away = 1 - lean * dy
                        val mx = floor(((cos * dx + sin * dy) / away + side / 2.0) / scale).toInt()
                        val my = floor(((cos * dy - sin * dx) / away + side / 2.0) / scale).toInt()
                        if (mx in 0 until modules.width && my in 0 until modules.height) {
                            paper++
                            if (modules[mx, my]) dark++
                        }
                    }
                }
                sharp[y * width + x] = (GROUND * (SUB * SUB - paper) + WHITE * (paper - dark) + BLACK * dark) / (SUB * SUB)
            }
        }
        val plane = ByteArray(rowStride * height)
        val grain = java.util.Random(text.length.toLong())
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
                val level = sum / count + if (noise > 0) grain.nextGaussian() * noise else 0.0
                plane[y * rowStride + x] = level.toInt().coerceIn(0, 255).toByte()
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

        val RATES = """
            straight, version 29: 16, then 20 of 20
            straight, version 32: 12, then 18 of 20
            straight, version 36: 5, then 14 of 20
            straight, version 40: 10, then 11 of 20
            tilted, noisy, version 29: 6, then 17 of 20
            tilted, noisy, version 32: 2, then 9 of 20
            tilted, noisy, version 36: 0, then 5 of 20
            tilted, noisy, version 40: 0, then 4 of 20
        """.trimIndent()

        const val FILL = 0.7
        const val SUB = 3
        const val GROUND = 200f
        const val WHITE = 225f
        const val BLACK = 35f

        /** A talosconfig of exactly [bytes] bytes, shaped as `talosctl` writes one, with random blobs for CA, certificate and key. */
        fun talosconfigOf(bytes: Int, seed: Int = bytes): String {
            val random = Random(seed)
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

    private fun assertClean(decoder: QrFrameDecoder) {
        assertTrue(decoder.luminance.all { it == 0.toByte() }, "the frame stayed in memory")
        assertTrue(decoder.enlarged.all { it == 0.toByte() }, "the enlarged frame stayed in memory")
    }

    /**
     * ZXing's own reader, keeping what it was given and what it returned, for the tests of the zeroing. With [failFirst]
     * it misses the code in the first picture, so the second pass is the one that reads it.
     */
    private class CapturingReader(private val failFirst: Boolean = false) : (BinaryBitmap) -> Result {
        private val zxing = QrFrameDecoder.zxing()
        val bitmaps = mutableListOf<BinaryBitmap>()
        val bitmap: BinaryBitmap? get() = bitmaps.lastOrNull()
        var result: Result? = null

        override fun invoke(image: BinaryBitmap): Result {
            bitmaps += image
            if (failFirst && bitmaps.size == 1) {
                image.blackMatrix
                throw NotFoundException.getNotFoundInstance()
            }
            return zxing(image).also { result = it }
        }
    }

    private fun assertBlank(matrix: BitMatrix) {
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) assertFalse(matrix[x, y], "the binarised frame stayed at $x,$y")
        }
    }
}
