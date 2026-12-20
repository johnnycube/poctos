package io.github.johnnycube.poctos.app.platform

import android.os.Build
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.TypedText
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.feature.logs.LogsScreen
import io.github.johnnycube.poctos.feature.logs.LogsState
import io.github.johnnycube.poctos.feature.logs.LogsTags
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.input.PrivateKeyboard
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.write.TYPED_FIELD_TAG
import io.github.johnnycube.poctos.ui.write.WriteConfirmation
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The keyboard privacy as the app wires it: a private field below [ProvideKeyboardPrivacy]
 * hands the platform an `EditorInfo` that asks for no learning and no suggestions, through Compose's real input
 * session; and the app's root provides it, so no screen has to. On API 30, like the other activity tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R])
class KeyboardPrivacyWiringTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun focusedAttributes(private: Boolean): EditorInfo = attributesOf(FIELD) {
        val state = rememberTextFieldState("name: web")
        if (private) {
            PrivateKeyboard { BasicTextField(state, Modifier.testTag(FIELD)) }
        } else {
            BasicTextField(state, Modifier.testTag(FIELD))
        }
    }

    /** What the field with [tag] in [content] tells the platform once it has the focus, below the app's provider. */
    private fun attributesOf(tag: String, content: @Composable () -> Unit): EditorInfo {
        compose.setContent { PoctosTheme { ProvideKeyboardPrivacy(content) } }
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
        val view = assertNotNull(compose.activity.window.decorView.findFocus(), "the field's view has the focus")
        val attributes = EditorInfo()
        assertNotNull(view.onCreateInputConnection(attributes), "an input session is open")
        return attributes
    }

    @Test
    fun aPrivateFieldAsksTheKeyboardForNoLearningAndNoSuggestions() {
        val attributes = focusedAttributes(private = true)
        assertTrue(attributes.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        assertTrue(attributes.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0)
        assertEquals(0, attributes.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
    }

    /** The control: a field that is not private keeps Compose's request, so the test above sees the provider's work. */
    @Test
    fun aFieldThatIsNotPrivateKeepsComposesRequest() {
        val attributes = focusedAttributes(private = false)
        assertEquals(0, attributes.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
    }

    /**
     * The app's two private fields themselves, with the keyboard options they have: the log's filter and the typed
     * hostname of a shutdown. Both flags leave the app; Gboard still showed suggestions in the filter on an emulator
     * (13 December 2026), which is the keyboard's choice. Planted: the filter taken out of `PrivateKeyboard`.
     */
    @Test
    fun theLogsFilterAsksForBothFlags() {
        val attributes = attributesOf(LogsTags.FILTER) {
            val route = Route.Logs(ClusterId("c"), "10.20.0.21", "talos-worker-1", controlPlane = false)
            LogsScreen(LogsState(route), onIntent = {}, onCopy = { true })
        }
        assertPrivate(attributes)
    }

    @Test
    fun theTypedHostnameAsksForBothFlags() {
        val attributes = attributesOf(TYPED_FIELD_TAG) {
            val plan = WritePlan.Ready(
                cluster = ClusterId("c"),
                clusterName = "homelab",
                roles = listOf("os:admin"),
                target = WriteTarget("10.20.0.22", "talos-worker-2", controlPlane = false),
                action = MachineActionKind.SHUTDOWN,
                friction = WriteFriction.TypedHostname("talos-worker-2"),
                etcd = null,
                previousUnknown = null,
            )
            WriteConfirmation(plan, TypedText(), "Keep running", onConfirm = {}, onCancel = {})
        }
        assertPrivate(attributes)
    }

    private fun assertPrivate(attributes: EditorInfo) {
        assertTrue(attributes.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        assertTrue(attributes.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0)
        assertEquals(InputType.TYPE_CLASS_TEXT, attributes.inputType and InputType.TYPE_MASK_CLASS)
        assertEquals(0, attributes.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
    }

    /**
     * The root of the app provides it, around the lock screen and the shell; [KeyboardPrivacyProvidersTest] finds no
     * other provider in any module. A Compose test of the whole app needs its graph; the source says it as plainly.
     */
    @Test
    fun theAppsRootProvidesTheAndroidKeyboardPrivacy() {
        val app = File("src/main/kotlin/io/github/johnnycube/poctos/app/PoctosApp.kt").readText()
        val root = app.substringAfter("fun PoctosApp(").substringBefore("fun Unlocked(")
        val around = """ProvideClipboard\([^)]*\)\s*\{\s*ProvideKeyboardPrivacy\s*\{\s*""" +
            """ProvideScreenReader\(memory\)\s*\{\s*AdaptiveLayout"""
        assertTrue(Regex(around).containsMatchIn(root), root)
    }

    private companion object {
        const val FIELD = "field"
    }
}
