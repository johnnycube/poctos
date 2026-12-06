package io.github.johnnycube.poctos.ui.clipboard

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

@Suppress("DEPRECATION")
class CopyTextTest {
    private class RecordingClipboard : ClipboardManager {
        var copied: AnnotatedString? = null

        override fun getText(): AnnotatedString? = copied

        override fun setText(annotatedString: AnnotatedString) {
            copied = annotatedString
        }
    }

    @Test
    fun copiesPlainText() = runComposeUiTest(testTimeout = 5.minutes) {
        val clipboard = RecordingClipboard()
        setContent {
            CompositionLocalProvider(LocalClipboardManager provides clipboard) {
                val copy = rememberCopyText()
                Button(onClick = { copy("kubectl auth can-i list pods -n shop") }) { Text("Copy") }
            }
        }

        onNodeWithText("Copy").performClick()

        assertEquals("kubectl auth can-i list pods -n shop", clipboard.copied?.text)
    }
}
