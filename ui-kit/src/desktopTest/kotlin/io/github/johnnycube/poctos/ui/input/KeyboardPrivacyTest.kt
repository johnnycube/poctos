package io.github.johnnycube.poctos.ui.input

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Private fields reach the platform's keyboard request through the provided [KeyboardPrivacy], and only there. */
class KeyboardPrivacyTest {
    @Test
    fun withoutAPlatformTheContentIsDrawnAsItIs() = runDesktopComposeUiTest {
        setContent { PrivateKeyboard { Text("field") } }
        onNodeWithText("field").assertExists()
    }

    @Test
    fun theProvidedPrivacyWrapsTheContent() = runDesktopComposeUiTest {
        var wrapped = 0
        val platform = object : KeyboardPrivacy {
            @Composable
            override fun Private(content: @Composable () -> Unit) {
                wrapped++
                content()
            }
        }
        setContent {
            CompositionLocalProvider(LocalKeyboardPrivacy provides platform) { PrivateKeyboard { Text("field") } }
        }
        onNodeWithText("field").assertExists()
        assertEquals(1, wrapped)
    }
}
