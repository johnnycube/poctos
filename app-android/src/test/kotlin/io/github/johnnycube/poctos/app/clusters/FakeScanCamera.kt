package io.github.johnnycube.poctos.app.clusters

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageProxy
import androidx.camera.core.UseCase
import androidx.lifecycle.LifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.util.concurrent.ExecutionException

/**
 * A camera for the scanner's tests (review of 0.5.1, L1): Robolectric has no camera, and the real bind is what hands the
 * scanner its release. It records the calls the scanner makes, in order: `bind` and `unbindAll`.
 */
internal class FakeScanCamera : ScanCamera {
    val calls = mutableListOf<String>()

    /** What the next binds throw, as CameraX does for a camera it cannot open with these use cases. */
    var bindFailure: RuntimeException? = null

    /** The unbinds after the last bind: the camera let go of once the use cases were handed over. */
    val releasesAfterBind: Int
        get() {
            val bind = calls.lastIndexOf("bind")
            return if (bind < 0) 0 else calls.drop(bind + 1).count { it == "unbindAll" }
        }

    override fun bind(owner: LifecycleOwner, selector: CameraSelector, vararg useCases: UseCase) {
        calls += "bind"
        bindFailure?.let { throw it }
    }

    override fun unbindAll() {
        calls += "unbindAll"
    }
}

/** A provider the test makes ready, or fails, when it wants, as CameraX's future hands it over on the main thread. */
internal class PendingCameraProvider {
    private var onReady: ((() -> ScanCamera) -> Unit)? = null

    val provide: (Context, (() -> ScanCamera) -> Unit) -> Unit = { _, ready -> onReady = ready }

    fun ready(camera: ScanCamera) = checkNotNull(onReady).invoke { camera }

    fun fail(failure: Exception) = checkNotNull(onReady).invoke { throw ExecutionException(failure) }
}

/**
 * A camera frame of 640x480 luminance with the QR code of [text] in its middle (none when it is empty), as the analysis hands it
 * over. [onRead]
 * runs on the analysis thread as the scanner takes the pixels.
 */
internal fun qrFrame(text: String, onRead: () -> Unit = {}): ImageProxy {
    val width = 640
    val height = 480
    val luminance = ByteArray(width * height) { 0xd0.toByte() }
    if (text.isNotEmpty()) {
        val modules = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 400, 400)
        val left = (width - modules.width) / 2
        val top = (height - modules.height) / 2
        for (y in 0 until modules.height) {
            for (x in 0 until modules.width) {
                if (modules[x, y]) luminance[(top + y) * width + left + x] = 0x20
            }
        }
    }
    val planeType = ImageProxy.PlaneProxy::class.java
    val plane = Proxy.newProxyInstance(planeType.classLoader, arrayOf(planeType)) { _, method, _ ->
        when (method.name) {
            "getBuffer" -> ByteBuffer.wrap(luminance).also { onRead() }
            "getRowStride" -> width
            "getPixelStride" -> 1
            else -> null
        }
    } as ImageProxy.PlaneProxy
    return Proxy.newProxyInstance(ImageProxy::class.java.classLoader, arrayOf(ImageProxy::class.java)) { _, method, _ ->
        when (method.name) {
            "getPlanes" -> arrayOf(plane)
            "getWidth" -> width
            "getHeight" -> height
            "getFormat" -> 35
            else -> null
        }
    } as ImageProxy
}
