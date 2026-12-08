package io.github.johnnycube.poctos.app.clipboard

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Owner decision Q59 in a text field, such as the filter of a log: the menu adds Cut and Paste to Copy and Select all,
 * and no other app. The selection menu of read-only text: `SelectionCopyTest`. Native graphics and API 30 for the same
 * reasons as there. Ported from pock8s.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R], shadows = [NoMagnifier::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextFieldMenuTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val toolbar = TestToolbar()

    @Test
    fun theMenuOfATextFieldAddsCutAndPasteOnly() {
        installTextProcessor(compose.activity)
        // Something to paste, so the menu offers Paste.
        ApplicationProvider.getApplicationContext<Application>().getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("other app", "talos-worker-2"))
        compose.setContent {
            CompositionLocalProvider(LocalTextContextMenuToolbarProvider provides toolbar) {
                var value by remember { mutableStateOf(TextFieldValue("token abc123")) }
                BasicTextField(value, onValueChange = { value = it }, modifier = Modifier.testTag(FIELD))
            }
        }

        compose.onNodeWithTag(FIELD).performTouchInput { longClick() }
        compose.waitForIdle()

        val keys = toolbar.components().map { it.key }.toSet()
        assertTrue(TextContextMenuKeys.CopyKey in keys, keys.toString())
        val standard = setOf(TextContextMenuKeys.CutKey, TextContextMenuKeys.CopyKey, TextContextMenuKeys.PasteKey, TextContextMenuKeys.SelectAllKey)
        assertEquals(emptySet(), keys - standard, "nothing but cut, copy, paste and select all")
    }

    private companion object {
        const val FIELD = "field"
    }
}
