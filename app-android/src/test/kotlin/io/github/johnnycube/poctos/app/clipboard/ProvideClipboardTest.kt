package io.github.johnnycube.poctos.app.clipboard

import android.app.Application
import android.content.ClipboardManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.window.Popup
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.ui.clipboard.GuardedClipboard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Compose's own copies, through the real text field and the real platform clipboard: they must reach
 * [SensitiveClipboard] through `LocalClipboard`. Guards against a Compose release that copies through another local.
 * On API 30, like the other activity tests: the app's window policy needs a permission Robolectric does not grant on 36.
 * The flag's key is the same string there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R])
class ProvideClipboardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val system = application.getSystemService(ClipboardManager::class.java)
    private val scope = CoroutineScope(SupervisorJob())

    @After
    fun tearDown() = scope.cancel()

    @Composable
    private fun SelectedField() {
        BasicTextField(
            value = TextFieldValue("token=abc123", selection = TextRange(0, 12)),
            onValueChange = {},
            modifier = Modifier.testTag(FIELD),
        )
    }

    private fun copyFromTheField() {
        compose.onNodeWithTag(FIELD).performSemanticsAction(SemanticsActions.CopyText)
        compose.waitForIdle()
    }

    private val flaggedSensitive: Boolean
        get() = system.primaryClipDescription?.extras?.getBoolean(AndroidClipboardPort.LEGACY_EXTRA_IS_SENSITIVE) == true

    @Test
    fun aCopyOutOfATextFieldIsSensitive() {
        val clipboard = SensitiveClipboard(AndroidClipboardPort(application), scope)
        compose.setContent { ProvideClipboard(clipboard) { SelectedField() } }

        copyFromTheField()

        assertEquals("token=abc123", system.primaryClip?.getItemAt(0)?.text?.toString())
        assertTrue(flaggedSensitive)
        clipboard.onLock()
        assertFalse(system.hasPrimaryClip() && system.primaryClip?.getItemAt(0)?.text == "token=abc123")
    }

    /** The control: without the provider the same copy is plain, so the test above sees the provider's work. */
    @Test
    fun withoutTheProviderTheSameCopyIsPlain() {
        compose.setContent { SelectedField() }

        copyFromTheField()

        assertEquals("token=abc123", system.primaryClip?.getItemAt(0)?.text?.toString())
        assertFalse(flaggedSensitive)
    }

    /**
     * A platform window (a popup, a dialog, a menu) gets the platform clipboard again from Compose, so the root's
     * provider does not reach a field in it. `GuardedClipboard` in the window does.
     */
    @Test
    fun aCopyInAPlatformWindowIsSensitiveInsideGuardedClipboard() {
        val clipboard = SensitiveClipboard(AndroidClipboardPort(application), scope)
        compose.setContent { ProvideClipboard(clipboard) { Popup { GuardedClipboard { SelectedField() } } } }

        copyFromTheField()

        assertEquals("token=abc123", system.primaryClip?.getItemAt(0)?.text?.toString())
        assertTrue(flaggedSensitive)
    }

    /** The control: without `GuardedClipboard` the window's copy is plain although the root has the provider. */
    @Test
    fun aCopyInAPlatformWindowWithoutGuardedClipboardIsPlain() {
        val clipboard = SensitiveClipboard(AndroidClipboardPort(application), scope)
        compose.setContent { ProvideClipboard(clipboard) { Popup { SelectedField() } } }

        copyFromTheField()

        assertEquals("token=abc123", system.primaryClip?.getItemAt(0)?.text?.toString())
        assertFalse(flaggedSensitive)
    }

    private companion object {
        const val FIELD = "field"
    }
}
