package io.github.johnnycube.poctos.app.clipboard

import android.content.ClipboardManager
import android.content.Context
import io.github.johnnycube.poctos.app.clusters.talosconfigFromText
import io.github.johnnycube.poctos.feature.clusters.SourceResult

/**
 * The import's paste: reads the clipboard's text and clears it. A pasted talosconfig holds a private key, so the
 * clipboard is cleared as soon as it has been read; otherwise every app with clipboard access, and the keyboard's
 * clipboard history, could keep it. The text follows the rules of a file (`talosconfigFromText`) and is not logged.
 *
 * Here and not beside the file picker and the scanner, whose package names no clipboard (`ScannerArchitectureTest`).
 * Call on the main thread while the app has focus, as Android requires.
 */
fun pasteTalosconfig(context: Context): SourceResult {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return SourceResult.Nothing
    val clip = clipboard.primaryClip ?: return SourceResult.Nothing
    val text = (0 until clip.itemCount).firstNotNullOfOrNull { clip.getItemAt(it).text?.toString() }
    clipboard.clearPrimaryClip()
    return if (text.isNullOrEmpty()) SourceResult.Nothing else talosconfigFromText(text)
}
