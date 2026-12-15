package io.github.johnnycube.poctos.app

import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.input.key.nativeKeyCode
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.ScreenKeys

/**
 * What Android's own overview of the keyboard shortcuts shows of poctos: the keys that work on the screen as it is, from
 * the same list that answers them ([AppKey]). It is empty while the app is locked, since only the unlocked app shows it.
 *
 * The overview is a window of the system, without poctos's FLAG_SECURE, so it names no cluster and no machine.
 */
class ShortcutOverview {
    private var listed: List<Pair<AppKey, String>> = emptyList()

    /** Keeps the list at what [keys] answer now, while this is composed. */
    @Composable
    fun Show(keys: ScreenKeys) {
        val now = keys.available.map { it to it.label() }
        SideEffect { listed = now }
        DisposableEffect(Unit) { onDispose { listed = emptyList() } }
    }

    /** Null when no key works, as while the app is locked. */
    fun group(title: String): KeyboardShortcutGroup? =
        if (listed.isEmpty()) null else KeyboardShortcutGroup(title, listed.map { (key, label) -> key.info(label) })

    private fun AppKey.info(label: String): KeyboardShortcutInfo {
        val modifiers = if (ctrl) KeyEvent.META_CTRL_ON else 0
        val typed = character
        return if (typed != null) {
            KeyboardShortcutInfo(label, typed, modifiers)
        } else {
            KeyboardShortcutInfo(label, key.nativeKeyCode, modifiers)
        }
    }
}
