package io.github.johnnycube.poctos.app.clipboard

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.AndroidClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import io.github.johnnycube.poctos.ui.clipboard.ClipboardGuard
import io.github.johnnycube.poctos.ui.clipboard.GuardedClipboard
import io.github.johnnycube.poctos.ui.clipboard.LocalClipboardGuard
import io.github.johnnycube.poctos.ui.clipboard.LocalTextCopier
import io.github.johnnycube.poctos.ui.clipboard.withoutRenderMarks

/**
 * Routes every copy of [content] through [clipboard]: the copy buttons through `LocalTextCopier`, which say per button
 * whether the text may hold a secret, and what Compose copies by itself (selected text, copy and cut in a text field)
 * through `LocalClipboard`. The app cannot tell what the user selected (a log line, a pasted talosconfig), so those
 * copies count as sensitive. A platform window gets the platform clipboard back from Compose; `GuardedClipboard` in it
 * applies the same [ClipboardGuard] again. Window focus is when the clipboard can be read again, so a clear that had to
 * wait runs then.
 */
@Composable
fun ProvideClipboard(clipboard: SensitiveClipboard, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val guard = remember(clipboard, context) {
        ClipboardGuard { platform ->
            platform as? SensitiveComposeClipboard ?: SensitiveComposeClipboard(platform, clipboard, context)
        }
    }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (focused) clipboard.onReadable() }
    CompositionLocalProvider(LocalClipboardGuard provides guard, LocalTextCopier provides clipboard) {
        GuardedClipboard(content)
    }
}

/**
 * Compose's clipboard with every write made a sensitive copy, without the invisible marks the screen draws around a value
 * ([withoutRenderMarks]). Reading (paste) goes to the platform unchanged.
 */
class SensitiveComposeClipboard(
    private val platform: Clipboard,
    private val clipboard: SensitiveClipboard,
    private val context: Context,
) : AndroidClipboard {
    override suspend fun getClipEntry(): ClipEntry? = platform.getClipEntry()

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val clip = clipEntry?.clipData
        if (clip == null || clip.itemCount == 0) {
            platform.setClipEntry(clipEntry)
            return
        }
        val text = (0 until clip.itemCount).joinToString("\n") { clip.getItemAt(it).coerceToText(context) }
        clipboard.copy(withoutRenderMarks(text), sensitive = true)
    }

    override val clipboardManager: ClipboardManager =
        (platform as? AndroidClipboard)?.clipboardManager ?: context.getSystemService(ClipboardManager::class.java)
}
