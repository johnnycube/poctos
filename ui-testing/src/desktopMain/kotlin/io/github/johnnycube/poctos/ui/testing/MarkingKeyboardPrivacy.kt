package io.github.johnnycube.poctos.ui.testing

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import io.github.johnnycube.poctos.ui.input.KeyboardPrivacy
import io.github.johnnycube.poctos.ui.input.LocalKeyboardPrivacy

/**
 * A stand-in for the platform's keyboard privacy that marks what it wraps (pock8s's A4 security review L2): a test finds a field
 * below a node tagged [PRIVATE_KEYBOARD_TAG] only when the field asks for privacy, and [wrapped] counts the requests.
 * Without it, dropping `PrivateKeyboard` from a field would pass every desktop test, since the default draws as it is.
 */
class MarkingKeyboardPrivacy : KeyboardPrivacy {
    var wrapped: Int = 0
        private set

    @Composable
    override fun Private(content: @Composable () -> Unit) {
        wrapped++
        Box(Modifier.testTag(PRIVATE_KEYBOARD_TAG)) { content() }
    }

    /** Draws [content] with this privacy provided, as the app's root provides the platform's. */
    @Composable
    fun Provide(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalKeyboardPrivacy provides this, content = content)
    }

    companion object {
        const val PRIVATE_KEYBOARD_TAG: String = "private-keyboard"
    }
}
