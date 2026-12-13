package io.github.johnnycube.poctos.app.platform

import android.os.Build
import android.text.InputType
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The keyboard request of a private field, as pock8s's: no personalised learning, no suggestions, no correction. */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class AndroidKeyboardPrivacyTest {
    private val connection = BaseInputConnection(android.view.View(ApplicationProvider.getApplicationContext()), true)

    /** What Compose fills in for a multi-line text field with autocorrect on, as a field without its own options would. */
    private val compose = request { attributes ->
        attributes.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        attributes.imeOptions = EditorInfo.IME_ACTION_NONE
    }

    private fun request(fill: (EditorInfo) -> Unit) = object : PlatformTextInputMethodRequest {
        override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
            fill(outAttributes)
            return connection
        }
    }

    @Test
    fun theRequestAsksForNoLearningAndNoSuggestions() {
        val attributes = EditorInfo()
        val made: InputConnection = PrivateRequest(compose).createInputConnection(attributes)
        assertSame(connection, made, "the field's own connection is used, unchanged")
        assertTrue(attributes.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        assertTrue(attributes.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0)
        assertEquals(0, attributes.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
        // What the field asked for otherwise stays.
        assertEquals(InputType.TYPE_CLASS_TEXT, attributes.inputType and InputType.TYPE_MASK_CLASS)
        assertTrue(attributes.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0)
        assertEquals(EditorInfo.IME_ACTION_NONE, attributes.imeOptions and EditorInfo.IME_MASK_ACTION)
    }

    /** A number field has no suggestions to turn off; its class is not changed into text. */
    @Test
    fun aFieldOtherThanTextKeepsItsClass() {
        val number = request { attributes -> attributes.inputType = InputType.TYPE_CLASS_NUMBER }
        val attributes = EditorInfo()
        PrivateRequest(number).createInputConnection(attributes)
        assertEquals(InputType.TYPE_CLASS_NUMBER, attributes.inputType)
        assertTrue(attributes.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
    }
}
