package io.github.johnnycube.poctos.ui.input

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * How a text field asks the platform's keyboard not to learn from what is typed into it: a keyboard that learns words
 * keeps them on the device and offers them elsewhere. pock8s's, which poctos takes for
 * uniformity (pock8s's A4, open question 4): pock8s wraps its YAML editor, its search and every typed confirmation;
 * poctos has the typed confirmation of a write, whose machine names a learning keyboard would offer in other apps,
 * and the log's filter, technical text that may name a host or a secret.
 *
 * The field's own `KeyboardOptions` turn autocorrect and capitals off. The rest needs the platform: on
 * Android the app provides [LocalKeyboardPrivacy] with an input interceptor that sets `IME_FLAG_NO_PERSONALIZED_LEARNING`
 * and `TYPE_TEXT_FLAG_NO_SUGGESTIONS` on the field's `EditorInfo`. Other platforms and tests have nothing to set and
 * draw the field as it is.
 *
 * Both are requests, which a keyboard may follow, follow in part or ignore. On an emulator (13 December 2026) Gboard went
 * into its incognito mode in the log's filter and still showed its strip of suggestions. So no text of the app, the guide
 * or the notes says that no suggestions appear.
 */
interface KeyboardPrivacy {
    @Composable
    fun Private(content: @Composable () -> Unit)

    companion object {
        /** Asks nothing of the platform: desktop, tests, and every platform without such a flag. */
        val None: KeyboardPrivacy = object : KeyboardPrivacy {
            @Composable
            override fun Private(content: @Composable () -> Unit) = content()
        }
    }
}

val LocalKeyboardPrivacy = staticCompositionLocalOf { KeyboardPrivacy.None }

/** [content]'s text fields, with the platform's keyboard asked not to learn from them ([KeyboardPrivacy]). */
@Composable
fun PrivateKeyboard(content: @Composable () -> Unit) = LocalKeyboardPrivacy.current.Private(content)
