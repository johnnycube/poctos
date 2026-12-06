package io.github.johnnycube.poctos.app.clusters

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import io.github.johnnycube.poctos.domain.model.SecretValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** What a source produced: the text, nothing (cancelled, empty clipboard), or something that is not a talosconfig. */
sealed interface SourceResult {
    data class Text(val text: SecretValue) : SourceResult

    data object Nothing : SourceResult

    data object Unreadable : SourceResult
}

/**
 * Where a talosconfig comes from: the system document picker or the clipboard.
 *
 * App-scoped, because the import waits for the picker in its ViewModel, which outlives the activity: [attach] registers
 * the result launcher in every new activity, so a result that arrives after a rotation reaches the same waiting
 * coroutine.
 *
 * The file is opened read-only through the content resolver and read once into memory up to [MAX_BYTES]: no persisted
 * URI permission, no copy, no cache file. A pasted talosconfig holds a private key, so the clipboard is cleared as soon
 * as it has been read; otherwise every app with clipboard access, and the keyboard's clipboard history, could keep it.
 * Nothing here is logged.
 */
class TalosconfigSources(private val application: Application) {
    private var openDocument: ActivityResultLauncher<Array<String>>? = null
    private var pendingFile: CompletableDeferred<Uri?>? = null

    /** Call from the activity's `onCreate`, before it is started. */
    fun attach(activity: ComponentActivity) {
        openDocument = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pendingFile?.complete(uri) }
    }

    suspend fun pickFile(): SourceResult = withContext(Dispatchers.Main) {
        val launcher = openDocument ?: return@withContext SourceResult.Unreadable
        val result = CompletableDeferred<Uri?>()
        pendingFile?.cancel()
        pendingFile = result
        try {
            // A talosconfig has no registered type and usually no extension.
            launcher.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            return@withContext SourceResult.Unreadable
        }
        val uri = result.await() ?: return@withContext SourceResult.Nothing
        read(uri)
    }

    /** Reads the clipboard's text and clears it. Call on the main thread while the app has focus, as Android requires. */
    fun pasteClipboard(): SourceResult {
        val clipboard = application.getSystemService(ClipboardManager::class.java) ?: return SourceResult.Nothing
        val clip = clipboard.primaryClip ?: return SourceResult.Nothing
        val text = (0 until clip.itemCount).firstNotNullOfOrNull { clip.getItemAt(it).text?.toString() }
        clipboard.clearPrimaryClip()
        return if (text.isNullOrEmpty()) SourceResult.Nothing else talosconfigFromText(text)
    }

    private suspend fun read(uri: Uri): SourceResult = withContext(Dispatchers.IO) {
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
