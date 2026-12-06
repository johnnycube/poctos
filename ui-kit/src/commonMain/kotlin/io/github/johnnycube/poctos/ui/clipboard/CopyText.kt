package io.github.johnnycube.poctos.ui.clipboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString

/**
 * Copies plain text: names, commands, masked YAML, never Secret values. The suspend `Clipboard` API has no common way
 * to build a text entry yet, so this uses the older manager, which every target implements. On Android the app lock
 * clears the clipboard if it still holds what the app put there.
 */
@Suppress("DEPRECATION")
@Composable
fun rememberCopyText(): (String) -> Unit {
    val clipboard = LocalClipboardManager.current
    return remember(clipboard) { { text -> clipboard.setText(AnnotatedString(text)) } }
}
