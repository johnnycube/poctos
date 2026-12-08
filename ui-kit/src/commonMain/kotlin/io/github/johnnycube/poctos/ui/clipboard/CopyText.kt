package io.github.johnnycube.poctos.ui.clipboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString

/**
 * Where the app's copy buttons put text. Every copy says whether it may hold a secret: a sensitive copy is hidden from
 * the clipboard preview and from keyboards, and taken off the clipboard again after a while (spec, "Security model").
 * The Android app provides one (`SensitiveClipboard`); without one, both kinds go to the platform clipboard as plain
 * text, which is what desktop tests and the targets without an app see. Either way the text loses the control characters
 * a terminal acts on ([pasteSafe]).
 */
fun interface TextCopier {
    fun copy(text: String, sensitive: Boolean)
}

/** The copier of the app; null means plain copies to the platform clipboard. */
val LocalTextCopier: ProvidableCompositionLocal<TextCopier?> = staticCompositionLocalOf { null }

/** Copies text that holds no secret: names, addresses, `talosctl` commands. Ported from pock8s, as its rules are shared. */
@Composable
fun rememberCopyText(): (String) -> Unit = rememberCopy(sensitive = false)

/**
 * Copies text that may hold a secret: log lines, which carry tokens more often than they should, and anything read from
 * a machine's configuration. When in doubt, copy with this. On a target
 * without a [TextCopier] (desktop, iOS today) the copy is plain: nothing flags or clears it there.
 */
@Composable
fun rememberCopySensitiveText(): (String) -> Unit = rememberCopy(sensitive = true)

/**
 * The suspend `Clipboard` API has no common way to build a text entry yet, so the fallback uses the older manager, which
 * every target implements.
 */
@Suppress("DEPRECATION")
@Composable
private fun rememberCopy(sensitive: Boolean): (String) -> Unit {
    val copier = LocalTextCopier.current
    val clipboard = LocalClipboardManager.current
    return remember(copier, clipboard, sensitive) {
        if (copier != null) {
            { text -> copier.copy(text, sensitive) }
        } else {
            { text -> clipboard.setText(AnnotatedString(pasteSafe(text))) }
        }
    }
}
