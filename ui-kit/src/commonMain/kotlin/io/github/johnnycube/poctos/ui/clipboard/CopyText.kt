package io.github.johnnycube.poctos.ui.clipboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

/**
 * Where the app's copy buttons put text. Every copy says whether it may hold a secret: a sensitive copy is flagged,
 * which hides it from the clipboard preview and asks keyboards to leave it out of their history, and taken off the
 * clipboard again after a while (spec, "Security model").
 * The Android app provides one (`SensitiveClipboard`); without one, both kinds go to the platform clipboard as plain
 * text, which is what desktop tests and the targets without an app see. Either way the text loses the control characters
 * a terminal acts on ([pasteSafe]).
 */
fun interface TextCopier {
    /** False when nothing was copied: the platform refused the text as too large, and the clipboard is as it was. */
    fun copy(text: String, sensitive: Boolean): Boolean

    /**
     * Whether a sensitive copy of the app is still on the clipboard as far as the copier knows: true from such a copy
     * until it is cleared or replaced, here or by another app, or the app locks, whose clear runs then or as soon as the
     * app can read the clipboard. A notice that says when the copy will be cleared goes when this turns false (pock8s's
     * third device walk, S9: "Copied…" stayed after the lock had cleared it; the same in poctos's log). A state, not an
     * event, since the lock removes the screens that would hear it. Null when the copier cannot tell, which is the
     * default: the notice keeps its own time. The same as pock8s's.
     */
    val sensitiveCopyHeld: StateFlow<Boolean>? get() = null
}

/** The copier of the app; null means plain copies to the platform clipboard. */
val LocalTextCopier: ProvidableCompositionLocal<TextCopier?> = staticCompositionLocalOf { null }

/**
 * Copies text that holds no secret: names, addresses, `talosctl` commands. Ported from pock8s, as its rules are shared.
 * False when nothing was copied ([TextCopier.copy]): the screen says so instead of "Copied".
 */
@Composable
fun rememberCopyText(): (String) -> Boolean = rememberCopy(sensitive = false)

/**
 * Copies text that may hold a secret: log lines, which carry tokens more often than they should, and anything read from
 * a machine's configuration. When in doubt, copy with this. On a target
 * without a [TextCopier] (desktop, iOS today) the copy is plain: nothing flags or clears it there.
 * False when nothing was copied, as with [rememberCopyText].
 */
@Composable
fun rememberCopySensitiveText(): (String) -> Boolean = rememberCopy(sensitive = true)

/**
 * The suspend `Clipboard` API has no common way to build a text entry yet, so the fallback uses the older manager, which
 * every target implements.
 */
@Suppress("DEPRECATION")
@Composable
private fun rememberCopy(sensitive: Boolean): (String) -> Boolean {
    val copier = LocalTextCopier.current
    val clipboard = LocalClipboardManager.current
    return remember(copier, clipboard, sensitive) {
        if (copier != null) {
            { text -> copier.copy(text, sensitive) }
        } else {
            { text ->
                clipboard.setText(AnnotatedString(pasteSafe(text)))
                true
            }
        }
    }
}

/**
 * Calls [onGone] once the sensitive copy a notice speaks of has left the clipboard ([TextCopier.sensitiveCopyHeld] false),
 * at once if it is gone already, as after an unlock that found the screen's old notice. Nothing without a copier that
 * can tell. Compose it only while such a notice shows. The same as pock8s's.
 */
@Composable
fun WhenSensitiveCopyGone(onGone: () -> Unit) {
    val held = LocalTextCopier.current?.sensitiveCopyHeld ?: return
    val current by rememberUpdatedState(onGone)
    LaunchedEffect(held) {
        held.first { !it }
        current()
    }
}
