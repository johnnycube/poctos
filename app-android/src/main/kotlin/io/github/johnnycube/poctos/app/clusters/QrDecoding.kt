package io.github.johnnycube.poctos.app.clusters

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.Result
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

/** What a camera frame gave. The text is a talosconfig's key, so `toString` never shows it. */
sealed interface QrDecoded {
    class Text(val text: String) : QrDecoded {
        override fun toString(): String = "Text(${text.length} chars)"
    }

    /** One code of a series (QR structured append): poctos reads a talosconfig from a single code only (Q140). */
    data object PartOfSeries : QrDecoded

    /** More than a talosconfig in one code can be: only digits or capitals fit more, and a talosconfig is neither. */
    data object Oversized : QrDecoded
}

/** The most bytes one QR code holds: version 40, error correction L, byte mode. */
const val QR_MAX_BYTES: Int = 2953

/**
 * Decodes the luminance plane of camera frames with ZXing, on the device, without a network.
 *
 * Each frame is copied once into [luminance], row by row without the row padding, so ZXing reads that array itself
 * and makes no copy of the frame. Whatever the outcome, this decoder zeroes, before [decode] returns: the frame's copy,
 * ZXing's binarised picture of it (the bitmap's black matrix), and the byte arrays ZXing hands back with a result (the
 * code's raw codewords and its byte segments, each a copy of the talosconfig with its key).
 *
 * A frame that gives nothing is read once more: its centre square, drawn twice as large into [enlarged], which is zeroed
 * with the first copy. ZXing looks for the code's corners in steps of whole pixels, so a dense code (version 36, a
 * cluster made with Talos 1.15) is missed at some distances and read at others; the larger picture closes most of those
 * gaps (`QrDecodeTest` has the numbers). It costs several times the first pass, so it is left out once the scan ended.
 *
 * ZXing keeps other copies that this decoder cannot reach, until the garbage collector takes them: the sampled grid of
 * the code's modules (a `BitMatrix` of the detector), the array of all codewords the parser reads from it, each data
 * block's codewords, and the `StringBuilder` the text is assembled in. The decoded text is a String, which cannot be
 * overwritten; it is handed on once or dropped. Nothing is stored, logged or written. Not thread-safe: one analysis
 * thread uses one decoder. The same decoder as pock8s's.
 */
class QrFrameDecoder internal constructor(private val read: (BinaryBitmap) -> Result) {
    constructor() : this(zxing())

    /** The reused copy of a frame; internal for the test that proves it is zeroed. */
    internal var luminance: ByteArray = ByteArray(0)
        private set

    /** The reused picture of the second pass, empty until one was needed; internal for the same test. */
    internal var enlarged: ByteArray = ByteArray(0)
        private set

    /**
     * [plane] is the frame's Y plane, [rowStride] bytes a row and one byte a pixel (CameraX's YUV_420_888). Null when
     * the frame shows no readable QR code. [ended] says that nobody waits for an answer any more: then the second pass is
     * not begun.
     */
    fun decode(plane: ByteBuffer, rowStride: Int, width: Int, height: Int, ended: () -> Boolean = { false }): QrDecoded? {
        // No frame CameraX hands over has this shape; no message, which the scanner's sources never build.
        if (width <= 0 || height <= 0 || rowStride < width) throw IllegalArgumentException()
        // A plane shorter than its rows say is no frame to read.
        if (plane.remaining().toLong() < rowStride.toLong() * (height - 1) + width) return null
        val size = width * height
        if (luminance.size != size) luminance = ByteArray(size)
        try {
            val rows = plane.duplicate()
            val start = rows.position()
            for (row in 0 until height) {
                rows.position(start + row * rowStride)
                rows.get(luminance, row * width, width)
            }
            readPicture(luminance, width, height)?.let { return it }
            val side = minOf(width, height)
            // A frame this large has enough pixels a module already, and its enlarged copy would be large too.
            if (side > ENLARGE_MAX || ended()) return null
            enlargeCentre(width, height, side)
            return if (ended()) null else readPicture(enlarged, 2 * side, 2 * side)
        } finally {
            luminance.fill(0)
            enlarged.fill(0)
        }
    }

    /** One pass of ZXing over [picture], which it reads in place. Null when it finds no readable code. */
    private fun readPicture(picture: ByteArray, width: Int, height: Int): QrDecoded? {
        val bitmap = BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(picture, width, height, 0, 0, width, height, false)))
        try {
            val result = read(bitmap)
            return try {
                classify(result)
            } finally {
                wipe(result)
            }
        } catch (_: ReaderException) {
            return null
        } finally {
            // The binarised picture of the frame, kept by the bitmap; cleared, not left for the collector.
            try {
                bitmap.blackMatrix?.clear()
            } catch (_: ReaderException) {
                // No picture was made.
            }
        }
    }

    /** The centre square of the frame, [side] pixels wide, into [enlarged] at twice the size, between pixels linearly. */
    private fun enlargeCentre(width: Int, height: Int, side: Int) {
        val wide = 2 * side
        if (enlarged.size != wide * wide) enlarged = ByteArray(wide * wide)
        val left = (width - side) / 2
        val top = (height - side) / 2
        for (y in 0 until wide) {
            // The nearer source row or column counts three times, the one on the other side of the point once.
            val near = (top + y / 2) * width + left
            val far = (top + (y / 2 + if (y % 2 == 0) -1 else 1).coerceIn(0, side - 1)) * width + left
            for (x in 0 until wide) {
                val a = x / 2
                val b = (a + if (x % 2 == 0) -1 else 1).coerceIn(0, side - 1)
                val sum = 9 * (luminance[near + a].toInt() and 0xff) + 3 * (luminance[near + b].toInt() and 0xff) +
                    3 * (luminance[far + a].toInt() and 0xff) + (luminance[far + b].toInt() and 0xff)
                enlarged[y * wide + x] = ((sum + 8) / 16).toByte()
            }
        }
    }

    internal companion object {
        /** The largest short side of a frame that gets a second pass: 1440 pixels are 5 a module for the largest code. */
        const val ENLARGE_MAX = 1440

        /** ZXing's QR reader, reset after every frame. A parameter of the decoder so a test sees what ZXing was given. */
        fun zxing(): (BinaryBitmap) -> Result {
            val reader = QRCodeReader()
            return { bitmap ->
                try {
                    reader.decode(bitmap, HINTS)
                } finally {
                    reader.reset()
                }
            }
        }

        val HINTS: Map<DecodeHintType, Any> = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )

        /** A code of a series is refused whatever it holds; a text no single code of a talosconfig could be, too. */
        fun classify(result: Result): QrDecoded = when {
            result.resultMetadata?.containsKey(ResultMetadataType.STRUCTURED_APPEND_SEQUENCE) == true -> QrDecoded.PartOfSeries
            result.text.length > QR_MAX_BYTES || utf8Size(result.text) > QR_MAX_BYTES -> QrDecoded.Oversized
            else -> QrDecoded.Text(result.text)
        }

        /** The text's size in UTF-8, counted without encoding it: an encoded copy would be one more copy of the key. */
        fun utf8Size(text: String): Int {
            var size = 0
            var i = 0
            while (i < text.length) {
                val c = text[i]
                size += when {
                    c.code < 0x80 -> 1
                    c.code < 0x800 -> 2
                    c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate() -> 4.also { i++ }
                    else -> 3
                }
                i++
            }
            return size
        }

        /** Zeroes the byte copies of the code that a ZXing result carries: its raw codewords and its byte segments. */
        fun wipe(result: Result) {
            result.rawBytes?.fill(0)
            (result.resultMetadata?.get(ResultMetadataType.BYTE_SEGMENTS) as? List<*>)?.forEach { (it as? ByteArray)?.fill(0) }
        }
    }
}
