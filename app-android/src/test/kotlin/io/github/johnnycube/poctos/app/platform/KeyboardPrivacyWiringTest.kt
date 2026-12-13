package io.github.johnnycube.poctos.app.platform

import android.os.Build
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import io.github.johnnycube.poctos.ui.input.PrivateKeyboard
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
 * The keyboard privacy as the app wires it (pock8s's A4 security review L2): a private field below [ProvideKeyboardPrivacy]
 * hands the platform an `EditorInfo` that asks for no learning and no suggestions, through Compose's real input
 * session; and the app's root provides it, so no screen has to. On API 30, like the other activity tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R])
class KeyboardPrivacyWiringTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun focusedAttributes(private: Boolean): EditorInfo {
        compose.setContent {
            ProvideKeyboardPrivacy {
                val state = rememberTextFieldState("name: web")
                if (private) {
                    PrivateKeyboard { BasicTextField(state, Modifier.testTag(FIELD)) }
                } else {
                    BasicTextField(state, Modifier.testTag(FIELD))
                }
            }
        }
        compose.onNodeWithTag(FIELD).performClick()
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
     * The root of the app provides it, around the lock screen and the shell; [KeyboardPrivacyProvidersTest] finds no
     * other provider in any module. A Compose test of the whole app needs its graph; the source says it as plainly.
     */
    @Test
    fun theAppsRootProvidesTheAndroidKeyboardPrivacy() {
        val app = File("src/main/kotlin/io/github/johnnycube/poctos/app/PoctosApp.kt").readText()
        val root = app.substringAfter("fun PoctosApp(").substringBefore("fun Unlocked(")
        assertTrue(Regex("""ProvideClipboard\([^)]*\)\s*\{\s*ProvideKeyboardPrivacy\s*\{\s*AdaptiveLayout""").containsMatchIn(root), root)
    }

    private companion object {
        const val FIELD = "field"
    }
}
