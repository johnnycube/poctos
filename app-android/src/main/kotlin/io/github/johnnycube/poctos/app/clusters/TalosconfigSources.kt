package io.github.johnnycube.poctos.app.clusters

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import io.github.johnnycube.poctos.app.platform.openAppSettings
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.feature.clusters.ScanNotice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * What a source produced: the text, nothing (cancelled, empty clipboard), something that is not a talosconfig, or a scan
 * refused for a reason ([Refused]).
 */
sealed interface SourceResult {
    data class Text(val text: SecretValue) : SourceResult

    data object Nothing : SourceResult

    data object Unreadable : SourceResult

    data class Refused(val notice: ScanNotice) : SourceResult
}

/** What the camera permission request gave. */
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

/** What the system picker gave: a document, not read yet, or the result of a pick without one. */
sealed interface PickedFile {
    data class Document(val uri: Uri) : PickedFile

    data class Without(val result: SourceResult) : PickedFile
}

/**
 * The file import: [pick] shows the picker, and the picked file is read only inside [whileUnlocked], then [deliver]ed.
 * The picker is another app; while it is in front poctos is in the background and may lock (60 s). A file picked then
 * is never opened, so its key is never read into memory behind the lock screen, and nothing is delivered to the locked
 * app: after the unlock the user picks it again. A read that is already running when the app locks completes, since a
 * blocking read of the content resolver does not stop for a cancellation; its result is discarded.
 */
suspend fun readPickedFile(
    pick: suspend () -> PickedFile,
    read: suspend (Uri) -> SourceResult,
    whileUnlocked: WhileUnlocked,
    deliver: (SourceResult) -> Unit,
) {
    val picked = pick()
    whileUnlocked {
        deliver(
            when (picked) {
                is PickedFile.Document -> read(picked.uri)
                is PickedFile.Without -> picked.result
            },
        )
    }
}

/**
 * The QR import: [askCamera] asks for the camera over the import screen, then [scan] runs the scanner, only inside
 * [whileUnlocked], and its result is [deliver]ed there. The permission dialog can outlast a lock (the screen goes off
 * while it is shown); the scanner is then never opened over the locked app. A lock while the scanner is open cancels
 * the wait, and a code decoded in that instant is dropped with it: nothing scanned is parsed behind the lock screen.
 */
suspend fun readScan(
    askCamera: suspend () -> CameraAnswer,
    scan: suspend () -> SourceResult,
    whileUnlocked: WhileUnlocked,
    deliver: (SourceResult) -> Unit,
) {
    val refusal = when (askCamera()) {
        CameraAnswer.GRANTED -> null
        CameraAnswer.DISMISSED -> SourceResult.Nothing
        CameraAnswer.DENIED -> SourceResult.Refused(ScanNotice.CAMERA_DENIED)
        CameraAnswer.DENIED_FOR_GOOD -> SourceResult.Refused(ScanNotice.CAMERA_SETTINGS)
    }
    whileUnlocked { deliver(refusal ?: scan()) }
}

/**
 * Where a talosconfig comes from: the system document picker, the clipboard or the QR scanner.
 *
 * App-scoped, because the import waits for the picker in its ViewModel, which outlives the activity: [attach] registers
 * the result launcher in every new activity, so a result that arrives after a rotation reaches the same waiting
 * coroutine.
 *
 * The file is opened read-only through the content resolver and read once into memory up to [MAX_BYTES]: no persisted
 * URI permission, no copy, no cache file. A pasted talosconfig holds a private key, so the clipboard is cleared as soon
 * as it has been read; otherwise every app with clipboard access, and the keyboard's clipboard history, could keep it.
 * The scanned text goes from [QrScanActivity] straight to this object in memory ([deliverScan]), never through an
 * intent extra, and is handed on once. Nothing here is logged.
 *
 * The camera permission is asked here, when the user chose the QR code, and nowhere else. "Asked before" is a flag in
 * private, non-backed-up preferences (no secret), as for the local network permission.
 */
class TalosconfigSources(private val application: Application) {
    private val preferences = application.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private var activity: WeakReference<ComponentActivity>? = null
    private var openDocument: ActivityResultLauncher<Array<String>>? = null
    private var requestCamera: ActivityResultLauncher<String>? = null
    private var scanQr: ActivityResultLauncher<Intent>? = null
    private var pendingFile: CompletableDeferred<Uri?>? = null
    private var pendingCamera: CompletableDeferred<Boolean>? = null
    private var pendingScan: CompletableDeferred<Int>? = null
    private var scanned: QrDecoded? = null

    /** The QR import's run: a second tap while the camera is asked or the scanner is open starts nothing. */
    val scans = SingleFlight()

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

    /** Asks for the camera unless it is allowed already. Call it only when the user chose the QR code. */
    suspend fun askCamera(): CameraAnswer = withContext(Dispatchers.Main) {
        if (cameraGranted()) return@withContext CameraAnswer.GRANTED
        val launcher = requestCamera ?: return@withContext CameraAnswer.DISMISSED
        val answer = CompletableDeferred<Boolean>()
        pendingCamera?.cancel()
        pendingCamera = answer
        launcher.launch(Manifest.permission.CAMERA)
        val granted = answer.await()
        val host = activity?.get()?.takeUnless { it.isDestroyed }
        val rationale = host?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true
        if (rationale) preferences.edit().putBoolean(DENIED_ONCE, true).apply()
        cameraAnswer(granted, rationale, preferences.getBoolean(DENIED_ONCE, false))
    }

    /** Opens the app's settings and returns, once the user is back, whether the camera is allowed now. */
    suspend fun openCameraSettings(): Boolean {
        openAppSettings(application, activity?.get())
        return cameraGranted()
    }

    /**
     * Runs the scanner and returns what it read, through the same text rules as a paste. Without a camera, or when the
     * permission was taken back meanwhile, it says so; closed without a code, it gives nothing.
     */
    suspend fun scan(): SourceResult = withContext(Dispatchers.Main) {
        if (!application.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            return@withContext SourceResult.Refused(ScanNotice.NO_CAMERA)
        }
        val launcher = scanQr ?: return@withContext SourceResult.Refused(ScanNotice.NO_CAMERA)
        val result = CompletableDeferred<Int>()
        pendingScan?.cancel()
        pendingScan = result
        scanned = null
        try {
            launcher.launch(Intent(application, QrScanActivity::class.java))
            val code = result.await()
            val decoded = scanned
            when {
                code == Activity.RESULT_OK && decoded != null -> talosconfigFromScan(decoded)
                code == QrScanActivity.RESULT_CAMERA_DENIED -> SourceResult.Refused(ScanNotice.CAMERA_DENIED)
                code == QrScanActivity.RESULT_NO_CAMERA -> SourceResult.Refused(ScanNotice.NO_CAMERA)
                else -> SourceResult.Nothing
            }
        } catch (_: ActivityNotFoundException) {
            SourceResult.Refused(ScanNotice.NO_CAMERA)
        } finally {
            // Handed on once, or dropped with a cancelled wait (a lock). A lock cancels the await, not the deferred:
            // cancel and forget it too, or the scanner's delivery posted in that instant would find a scan waiting and
            // keep the private key here until the next scan.
            result.cancel()
            if (pendingScan === result) pendingScan = null
            scanned = null
        }
    }

    /** Called by [QrScanActivity] on the main thread with the first code it decoded; dropped unless a scan waits. */
    internal fun deliverScan(decoded: QrDecoded) {
        if (pendingScan?.isActive == true) scanned = decoded
    }

    /** For the tests: whether a decoded code is held between the scanner's delivery and [scan]'s return. */
    internal val holdsScan: Boolean get() = scanned != null

    private fun cameraGranted(): Boolean =
        application.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** Shows the system picker and returns what was picked, unread: [read] opens it, see [readPickedFile]. */
    suspend fun pickFile(): PickedFile = withContext(Dispatchers.Main) {
        val launcher = openDocument ?: return@withContext PickedFile.Without(SourceResult.Unreadable)
        val result = CompletableDeferred<Uri?>()
        pendingFile?.cancel()
        pendingFile = result
        try {
            // A talosconfig has no registered type and usually no extension.
            launcher.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            return@withContext PickedFile.Without(SourceResult.Unreadable)
        }
        result.await()?.let { PickedFile.Document(it) } ?: PickedFile.Without(SourceResult.Nothing)
    }

    /** Reads the clipboard's text and clears it. Call on the main thread while the app has focus, as Android requires. */
    fun pasteClipboard(): SourceResult {
        val clipboard = application.getSystemService(ClipboardManager::class.java) ?: return SourceResult.Nothing
        val clip = clipboard.primaryClip ?: return SourceResult.Nothing
        val text = (0 until clip.itemCount).firstNotNullOfOrNull { clip.getItemAt(it).text?.toString() }
        clipboard.clearPrimaryClip()
        return if (text.isNullOrEmpty()) SourceResult.Nothing else talosconfigFromText(text)
    }

    /** Reads the picked file once; the text holds a private key. */
    suspend fun read(uri: Uri): SourceResult = withContext(Dispatchers.IO) {
        try {
            val stream = application.contentResolver.openInputStream(uri) ?: return@withContext SourceResult.Unreadable
            talosconfigFromBytes(stream.use { it.readAtMost(MAX_BYTES + 1) })
        } catch (_: SecurityException) {
            SourceResult.Unreadable
        } catch (_: IOException) {
            SourceResult.Unreadable
        }
    }

    private fun InputStream.readAtMost(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (out.size() < limit) {
            val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private companion object {
        const val BUFFER = 8 * 1024
        const val PREFERENCES = "camera"
        const val DENIED_ONCE = "denied_once"
    }
}

/**
 * A decoded QR code, held to the rules of a paste. A code of a series is refused as too large (Q140: one plain-text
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

/** The bytes of a picked file: at most [MAX_BYTES], strict UTF-8, then the text rules. */
internal fun talosconfigFromBytes(bytes: ByteArray): SourceResult {
    if (bytes.size > MAX_BYTES) return SourceResult.Unreadable
    val text = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        // Malformed UTF-8 is binary data, not a talosconfig.
        return SourceResult.Unreadable
    }
    return talosconfigFromText(text)
}

/** Pasted or decoded text: no more characters than a file may have bytes, and no control characters but whitespace. */
internal fun talosconfigFromText(text: String): SourceResult = when {
    text.length > MAX_BYTES -> SourceResult.Unreadable
    text.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' } -> SourceResult.Unreadable
    else -> SourceResult.Text(SecretValue(text))
}
