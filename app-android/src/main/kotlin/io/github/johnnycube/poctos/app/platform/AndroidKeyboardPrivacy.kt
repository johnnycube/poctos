package io.github.johnnycube.poctos.app.platform

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import io.github.johnnycube.poctos.ui.input.KeyboardPrivacy
import io.github.johnnycube.poctos.ui.input.LocalKeyboardPrivacy

/**
 * Asks the keyboard not to learn from the text fields it wraps (pock8s's, as pock8s has it): Compose's
 * `KeyboardOptions` has no switch for `IME_FLAG_NO_PERSONALIZED_LEARNING`, so each input session's request is wrapped
 * and the flags are set on its `EditorInfo` after Compose filled it in. The typed confirmation of a write and the log's
 * filter use it. Both flags are requests: Gboard answered the first with its incognito mode and showed its suggestions all
 * the same ([KeyboardPrivacy]); what a keyboard does with them is outside poctos's reach, as in every app.
 */
@OptIn(ExperimentalComposeUiApi::class)
object AndroidKeyboardPrivacy : KeyboardPrivacy {
    @Composable
    override fun Private(content: @Composable () -> Unit) {
        InterceptPlatformTextInput(
            interceptor = { request, next -> next.startInputMethod(PrivateRequest(request)) },
            content = content,
        )
    }
}

/**
 * Gives every `PrivateKeyboard` below [content] the Android request (pock8s's A4 security review L1). The app's root
 * wraps all of it, so every screen's private fields, the confirmation sheet's included, get it without providing it
 * themselves.
 */
@Composable
fun ProvideKeyboardPrivacy(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalKeyboardPrivacy provides AndroidKeyboardPrivacy, content = content)
}

/** [request], with the flags that ask the keyboard for no personalised learning and no suggestions. */
@OptIn(ExperimentalComposeUiApi::class)
internal class PrivateRequest(private val request: PlatformTextInputMethodRequest) : PlatformTextInputMethodRequest by request {
    override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
        val connection = request.createInputConnection(outAttributes)
        applyTo(outAttributes)
        return connection
    }

    companion object {
        fun applyTo(attributes: EditorInfo) {
            attributes.imeOptions = attributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            if (attributes.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT) {
                attributes.inputType = attributes.inputType or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                // No correction either: Compose sets it from the field's options, which the fields turn off already.
                attributes.inputType = attributes.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT.inv()
            }
        }
    }
}
