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
import java.nio.BufferUnderflowException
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
 * and makes no copy of its own. Whatever the outcome, the copy and ZXing's binarised picture of it are zeroed before
 * [decode] returns: no picture of a code, which is a private key, waits in the heap for the next frame or for the
 * garbage collector. Nothing is stored, logged or written. Not thread-safe: one analysis thread uses one decoder.
 */
class QrFrameDecoder {
    /** The reused copy of a frame; internal for the test that proves it is zeroed. */
    internal var luminance: ByteArray = ByteArray(0)
        private set

    private val reader = QRCodeReader()

    /**
     * [plane] is the frame's Y plane, [rowStride] bytes a row and one byte a pixel (CameraX's YUV_420_888). Null when
     * the frame shows no readable QR code.
     */
    fun decode(plane: ByteBuffer, rowStride: Int, width: Int, height: Int): QrDecoded? {
        require(width > 0 && height > 0 && rowStride >= width) { "bad frame geometry" }
        val size = width * height
        if (luminance.size != size) luminance = ByteArray(size)
        var bitmap: BinaryBitmap? = null
        try {
            val rows = plane.duplicate()
            for (row in 0 until height) {
                rows.position(row * rowStride)
                rows.get(luminance, row * width, width)
            }
            val source = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
            bitmap = BinaryBitmap(HybridBinarizer(source))
            return classify(reader.decode(bitmap, HINTS))
        } catch (_: ReaderException) {
            return null
        } catch (_: BufferUnderflowException) {
            // A plane shorter than its geometry says: no frame to read.
            return null
        } catch (_: IllegalArgumentException) {
            // A row that starts beyond the plane: the same.
            return null
        } finally {
            luminance.fill(0)
            // The binarised picture of the frame, kept by the bitmap; cleared, not left for the collector.
            try {
                bitmap?.blackMatrix?.clear()
            } catch (_: ReaderException) {
                // No picture was made.
            }
            reader.reset()
        }
    }

    internal companion object {
        val HINTS: Map<DecodeHintType, Any> = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )

        /** A code of a series is refused whatever it holds; a text no single code of a talosconfig could be, too. */
        fun classify(result: Result): QrDecoded = when {
            result.resultMetadata?.containsKey(ResultMetadataType.STRUCTURED_APPEND_SEQUENCE) == true -> QrDecoded.PartOfSeries
            result.text.length > QR_MAX_BYTES || result.text.encodeToByteArray().size > QR_MAX_BYTES -> QrDecoded.Oversized
            else -> QrDecoded.Text(result.text)
        }
    }
}
