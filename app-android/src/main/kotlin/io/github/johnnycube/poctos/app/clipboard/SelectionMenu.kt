package io.github.johnnycube.poctos.app.clipboard

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi

/**
 * Takes the other apps out of the menu of selected text (pock8s's owner decision Q59, which the apps share). On Android,
 * Compose adds to the menu of a selection or a text field the apps that process text (Translate and the like,
 * `ACTION_PROCESS_TEXT`) and the actions the system's `TextClassifier` suggests for the selection. Both hand the text to
 * another app, without the sensitive flag and without the clear after 60 seconds, and smart selection sends every
 * long-pressed word to the classifier. One flag turns off both. Copy stays, sensitive and cleared ([SensitiveClipboard]),
 * as do Select all, Cut and Paste.
 *
 * Call it before the first composition: Compose reads the flag when it builds a menu.
 */
@OptIn(ExperimentalFoundationApi::class)
fun keepSelectionsInTheApp() {
    ComposeFoundationFlags.isSmartSelectionEnabled = false
}
