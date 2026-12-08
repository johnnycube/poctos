package io.github.johnnycube.poctos.ui.clipboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard

/**
 * Wraps the clipboard Compose copies to by itself (selected text, copy and cut in a text field), so those copies follow
 * the app's rules too. The Android app provides one that makes every such copy sensitive (`ProvideClipboard`). Ported
 * from pock8s, as its rules are shared.
 */
fun interface ClipboardGuard {
    fun guard(platform: Clipboard): Clipboard
}

/** The guard of the app; null means Compose copies to the platform clipboard. */
val LocalClipboardGuard: ProvidableCompositionLocal<ClipboardGuard?> = staticCompositionLocalOf { null }

/**
 * Puts [content] behind the app's [ClipboardGuard]. The app does this once at its root, and every screen and every
 * `Overlay` inherits it. A platform window does not: a `Dialog`, a `Popup`, a `DropdownMenu` or a `ModalBottomSheet` is
 * a window of its own, and Compose gives each window the platform clipboard again. poctos has none today; selectable or
 * editable text in such a window goes inside this, or a copy of it leaves the app unflagged and is never cleared.
 */
@Composable
fun GuardedClipboard(content: @Composable () -> Unit) {
    val guard = LocalClipboardGuard.current
    if (guard == null) {
        content()
        return
    }
    val platform = LocalClipboard.current
    val guarded = remember(guard, platform) { guard.guard(platform) }
    CompositionLocalProvider(LocalClipboard provides guarded, content = content)
}
