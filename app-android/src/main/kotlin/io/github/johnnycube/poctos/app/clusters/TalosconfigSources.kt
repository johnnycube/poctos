package io.github.johnnycube.poctos.app.clusters

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import io.github.johnnycube.poctos.app.lock.LockState
import io.github.johnnycube.poctos.app.platform.openAppSettings
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.feature.clusters.ScanNotice
import io.github.johnnycube.poctos.feature.clusters.SourceResult
import io.github.johnnycube.poctos.feature.clusters.TalosconfigPickers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

/** What the camera permission request gave. The same four answers as pock8s's. */
enum class CameraAnswer {
    GRANTED,

    /** The dialog was closed without an answer: nothing to say. */
    DISMISSED,

    /** Refused; Android asks again next time. */
    DENIED,

    /** Refused for good: Android no longer asks, only the app's settings can allow it. */
    DENIED_FOR_GOOD,
}

/**
 * Android does not report "don't ask again". `shouldShowRequestPermissionRationale` is true after one refusal only, and
 * false both before the first and after the last; so the first time it is seen true is remembered ([deniedBefore]), and
 * false after that means Android no longer asks. Since Android 11 the second refusal is the last.
 */
internal fun cameraAnswer(granted: Boolean, rationale: Boolean, deniedBefore: Boolean): CameraAnswer = when {
    granted -> CameraAnswer.GRANTED
    rationale -> CameraAnswer.DENIED
    deniedBefore -> CameraAnswer.DENIED_FOR_GOOD
    else -> CameraAnswer.DISMISSED
}

/**
 * Where a talosconfig comes from on Android: the system document picker and the QR scanner ([TalosconfigPickers]; the
 * clipboard is `pasteTalosconfig`'s). The same design as pock8s's `AndroidKubeconfigPickers`.
 *
 * App-scoped, because the import waits for the picker in its ViewModel, which outlives the activity: [attach] registers
 * the result launchers in every new activity, so a result that arrives after a rotation reaches the same waiting
 * coroutine. After process death no pick or scan waits, so a result that arrives then finds nothing to complete and is
 * dropped unread.
 *
 * The lock ([lockState]) decides what is handed over:
 * - A picked file is read only while the app is unlocked. The picker is another app, behind which poctos locks after
 *   60 s in the background or at once when the screen goes off, so only the document's address waits across a lock,
 *   and the document is opened after the unlock, once, bounded and strict ([DocumentReader]). A lock before the read
 *   ends drops it; a caller that is gone by then (the import left) reads nothing.
 * - The scanner opens only while the app is unlocked, and ends when the app locks ([QrScanHost.scanWanted]). A code is
 *   kept only when it arrives while a scan waits and the app is unlocked ([deliverScan], on the main thread, where the
 *   lock flips), and is handed on only if the app is still unlocked when the scanner's result comes back. A code decoded
 *   at or after a lock is dropped; a lock ends the wait and forgets the scan.
 *
 * The file is opened read-only through the content resolver and read into memory, never copied: no persisted URI
 * permission, no cache file. The scanned text goes from [QrScanActivity] straight to this object in memory, never
 * through an intent extra. Neither is logged.
 *
 * The camera permission is asked here, when the user chose the QR code, over the import screen, and nowhere else; a
 * device without a camera is told so before anything is asked. "Refused before" is a flag in private, non-backed-up
 * preferences (no secret), as for the local network permission, forgotten once the camera is allowed.
 */
class TalosconfigSources(
    private val application: Application,
    private val lockState: StateFlow<LockState>,
    private val reader: DocumentReader = DocumentReader(application.contentResolver),
    /** The platform's answer; a parameter because Robolectric answers it from its own permission state, not the test's. */
    private val askAgain: (Activity) -> Boolean = { it.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) },
) : TalosconfigPickers,
    QrScanHost {
    private val preferences = application.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private var activity: WeakReference<ComponentActivity>? = null
    private var openDocument: ActivityResultLauncher<Array<String>>? = null
    private var requestCamera: ActivityResultLauncher<String>? = null
    private var scanQr: ActivityResultLauncher<Intent>? = null
    private var pendingFile: CompletableDeferred<Uri?>? = null
    private var pendingCamera: CompletableDeferred<Boolean>? = null
    private var pendingScan: CompletableDeferred<Int>? = null
    private var scanned: QrDecoded? = null
    private val wanted = MutableStateFlow(false)

    private val unlocked: Boolean get() = lockState.value == LockState.Unlocked

    override val scanWanted: StateFlow<Boolean> = wanted.asStateFlow()

    /** Call from the activity's `onCreate`, before it is started. */
    fun attach(activity: ComponentActivity) {
        this.activity = WeakReference(activity)
        openDocument = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pendingFile?.complete(uri) }
        requestCamera = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            pendingCamera?.complete(granted)
        }
        scanQr = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pendingScan?.complete(result.resultCode)
        }
    }

    /** Shows the system picker, then reads the picked document after the unlock ([read]). */
    override suspend fun pickFile(reading: () -> Unit): SourceResult {
        val picked = withContext(Dispatchers.Main) {
            val launcher = openDocument ?: return@withContext null to SourceResult.Unreadable
            val result = CompletableDeferred<Uri?>()
            pendingFile?.cancel()
            pendingFile = result
            try {
                // A talosconfig has no registered type and usually no extension.
                launcher.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                pendingFile = null
                return@withContext null to SourceResult.Unreadable
            }
            // Delivered: the next pick starts clean, and a late result has nothing to complete.
            try {
                result.await() to SourceResult.Nothing
            } finally {
                if (pendingFile === result) pendingFile = null
            }
        }
        val uri = picked.first ?: return picked.second
        return read(uri, reading)
    }

    /**
     * Reads the document at [uri] once the app is unlocked, and hands it over only if the app is still unlocked when the
     * read ends. The bytes are zeroed once decoded, whatever the decoding gave.
     */
    internal suspend fun read(uri: Uri, reading: () -> Unit = {}): SourceResult =
        when (val read = reader.read(uri, MAX_BYTES, lockState.map { it == LockState.Unlocked }, reading)) {
            DocumentReader.Read.Unreadable -> SourceResult.Unreadable
            DocumentReader.Read.TimedOut -> SourceResult.TimedOut
            DocumentReader.Read.Busy -> SourceResult.Busy
            // Read across a lock: zeroed by the reader, and nothing is said to the locked app.
            DocumentReader.Read.Locked -> SourceResult.Dropped
            is DocumentReader.Read.Bytes -> talosconfigFromBytes(read.bytes)
        }

    /**
     * Asks for the camera, then runs the scanner and returns what it read, through the same text rules as a paste.
     * Without a camera it says so before it asks; closed without a code it gives nothing, and ended by a lock it drops
     * what the scanner read.
     */
    override suspend fun scanQr(): SourceResult = withContext(Dispatchers.Main) {
        if (!application.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            return@withContext SourceResult.Refused(ScanNotice.NO_CAMERA)
        }
        val refusal = when (askCamera()) {
            CameraAnswer.GRANTED -> null
            CameraAnswer.DISMISSED -> SourceResult.Nothing
            CameraAnswer.DENIED -> SourceResult.Refused(ScanNotice.CAMERA_DENIED)
            CameraAnswer.DENIED_FOR_GOOD -> SourceResult.Refused(ScanNotice.CAMERA_SETTINGS)
        }
        when {
            // The question can outlast a lock (the screen went off while it showed): no scanner opens over the locked
            // app, and nothing is said to it.
            !unlocked -> SourceResult.Dropped
            refusal != null -> refusal
            else -> scan()
        }
    }

    /** Opens the app's settings and returns, once the user is back, whether the camera is allowed now. */
    override suspend fun openCameraSettings(): Boolean {
        openAppSettings(application, activity?.get())
        return cameraGranted().also { if (it) forgetRefusal() }
    }

    /** Asks for the camera unless it is allowed already. Called only when the user chose the QR code. */
    private suspend fun askCamera(): CameraAnswer {
        if (cameraGranted()) return CameraAnswer.GRANTED.also { forgetRefusal() }
        val launcher = requestCamera ?: return CameraAnswer.DISMISSED
        val answer = CompletableDeferred<Boolean>()
        pendingCamera?.cancel()
        pendingCamera = answer
        val granted = try {
            launcher.launch(Manifest.permission.CAMERA)
            answer.await()
        } finally {
            if (pendingCamera === answer) pendingCamera = null
        }
        if (granted) return CameraAnswer.GRANTED.also { forgetRefusal() }
        val host = activity?.get()?.takeUnless { it.isDestroyed }
        val rationale = host?.let(askAgain) == true
        if (rationale) preferences.edit().putBoolean(DENIED_ONCE, true).apply()
        return cameraAnswer(granted, rationale, preferences.getBoolean(DENIED_ONCE, false))
    }

    /**
     * Allowed now: an earlier refusal no longer counts. Android asks again after the permission is revoked or a one-time
     * grant expired, and a refusal then is a first one again, not "no longer asks".
     */
    private fun forgetRefusal() {
        if (preferences.getBoolean(DENIED_ONCE, false)) preferences.edit().remove(DENIED_ONCE).apply()
    }

    private fun cameraGranted(): Boolean =
        application.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private suspend fun scan(): SourceResult {
        val launcher = scanQr ?: return SourceResult.Refused(ScanNotice.NO_CAMERA)
        val result = CompletableDeferred<Int>()
        pendingScan?.cancel()
        pendingScan = result
        scanned = null
        wanted.value = true
        return try {
            launcher.launch(Intent(application, QrScanActivity::class.java))
            val code = untilLocked(result)
            val decoded = scanned
            when {
                // Ended by a lock, or back after one: what the scanner read is dropped below.
                code == null || !unlocked -> SourceResult.Dropped
                code == Activity.RESULT_OK && decoded != null -> talosconfigFromScan(decoded)
                code == QrScanActivity.RESULT_CAMERA_DENIED -> SourceResult.Refused(ScanNotice.CAMERA_DENIED)
                code == QrScanActivity.RESULT_NO_CAMERA -> SourceResult.Refused(ScanNotice.NO_CAMERA)
                else -> SourceResult.Nothing
            }
        } catch (_: ActivityNotFoundException) {
            SourceResult.Refused(ScanNotice.NO_CAMERA)
        } finally {
            // Handed on once, or dropped with a wait the lock ended. A lock ends the await, not the deferred: cancel and
            // forget it too, so a delivery posted in that instant finds no scan waiting and keeps nothing.
            wanted.value = false
            result.cancel()
            if (pendingScan === result) pendingScan = null
            scanned = null
        }
    }

    /** The scanner's result code, or null when the app locks first. */
    private suspend fun untilLocked(result: Deferred<Int>): Int? = coroutineScope {
        val locked = async { lockState.first { it != LockState.Unlocked } }
        try {
            select {
                result.onAwait { it }
                locked.onAwait { null }
            }
        } finally {
            locked.cancel()
        }
    }

    /**
     * Called by [QrScanActivity] on the main thread with the first code it decoded. Kept only while a scan waits and the
     * app is unlocked; at or after a lock, or with no scan waiting (a late delivery, a scanner restored after the process
     * died), it is dropped.
     */
    override fun deliverScan(decoded: QrDecoded) {
        deliveries++
        if (pendingScan?.isActive == true && unlocked) scanned = decoded
    }

    /** For the wiring test: how many codes reached this object, kept or dropped. A count, never the code. */
    internal var deliveries: Int = 0
        private set

    /** For the tests: whether a decoded code is held between the scanner's delivery and [scanQr]'s return. */
    internal val holdsScan: Boolean get() = scanned != null

    private companion object {
        const val PREFERENCES = "camera"
        const val DENIED_ONCE = "denied_once"
    }
}

/**
 * A decoded QR code, held to the rules of a paste. A code of a series is refused as too large (poctos reads one plain-text
 * code); text that a single code of a talosconfig cannot be, or that breaks the paste rules, is not a talosconfig.
 */
internal fun talosconfigFromScan(decoded: QrDecoded): SourceResult = when (decoded) {
    QrDecoded.PartOfSeries -> SourceResult.Refused(ScanNotice.TOO_LARGE)
    QrDecoded.Oversized -> SourceResult.Refused(ScanNotice.NOT_A_TALOSCONFIG)
    is QrDecoded.Text -> when (val result = talosconfigFromText(decoded.text)) {
        SourceResult.Unreadable -> SourceResult.Refused(ScanNotice.NOT_A_TALOSCONFIG)
        else -> result
    }
}

/**
 * A talosconfig is a few kilobytes per context; 256 KiB holds dozens of contexts and keeps a wrong file (a disk image,
 * a video) from being read into memory.
 */
internal const val MAX_BYTES = 256 * 1024

/**
 * The bytes of a picked file: at most [MAX_BYTES], strict UTF-8, then the text rules. It takes the bytes over and zeroes
 * them whatever it gives, so no caller can forget to. It decodes into a character buffer it owns, made only after the
 * size check, and zeroes it whatever the decoding gave: a malformed byte after the key leaves the key in the characters
 * decoded so far, which a decoder of its own, with `CharsetDecoder.decode` throwing, would never hand back to zero.
 * UTF-8 never needs more characters than bytes, so a buffer of the bytes' size always fits. The String itself cannot be
 * zeroed. [chars] is a parameter for the tests, which hold the very buffer.
 */
internal fun talosconfigFromBytes(bytes: ByteArray, chars: CharBuffer? = null): SourceResult {
    try {
        if (bytes.size > MAX_BYTES) return SourceResult.Unreadable
        return talosconfigFromUtf8(bytes, chars ?: CharBuffer.allocate(bytes.size))
    } finally {
        bytes.fill(0)
    }
}

/** [bytes] as strict UTF-8 in [chars], which it zeroes whatever it gives, then the text rules. */
private fun talosconfigFromUtf8(bytes: ByteArray, chars: CharBuffer): SourceResult {
    try {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        // Malformed UTF-8 is binary data, not a talosconfig; an overflow cannot happen, and would not be read either.
        if (!decoder.decode(ByteBuffer.wrap(bytes), chars, true).isUnderflow) return SourceResult.Unreadable
        if (!decoder.flush(chars).isUnderflow) return SourceResult.Unreadable
        chars.flip()
        return talosconfigFromText(chars.toString())
    } finally {
        chars.clear()
        if (chars.hasArray()) chars.array().fill(Char(0))
    }
}

/** Pasted or decoded text: no more characters than a file may have bytes, and no control characters but whitespace. */
internal fun talosconfigFromText(text: String): SourceResult = when {
    text.length > MAX_BYTES -> SourceResult.Unreadable
    text.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' } -> SourceResult.Unreadable
    else -> SourceResult.Text(SecretValue(text))
}
