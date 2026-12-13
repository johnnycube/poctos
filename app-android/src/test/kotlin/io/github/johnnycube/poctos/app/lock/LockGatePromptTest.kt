package io.github.johnnycube.poctos.app.lock

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowViewRootImpl
import kotlin.test.assertEquals

/**
 * pock8s's third device walk, S9, whose lock gate poctos's copied: the lock screen asked for the prompt as the activity
 * resumed, before its window had the focus. The prompt took the focus about a second later, and when the unfrozen main
 * thread was slow, the window's gain and loss of the focus reached it together as one loss: the activity's focus
 * callback, which clears a due sensitive copy first, never ran with the focus, and the copy stayed under the prompt. The
 * gate asks only once the window has the focus, so that callback has run before the prompt can take it away.
 *
 * On API 30, like the other activity tests here that do not involve the app's window policy.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R])
class LockGatePromptTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun thePromptWaitsForTheWindowsFocus() {
        var prompts = 0
        var focused by mutableStateOf(false)
        // Robolectric gave the window the focus as the activity became visible; the gate also asks at a resume with it.
        compose.runOnUiThread { Shadow.extract<ShadowViewRootImpl>(compose.activity.window.decorView.parent).callWindowFocusChanged(false) }
        compose.setContent {
            PoctosTheme {
                LockGate(
                    state = LockState.Locked(),
                    softwareKeys = false,
                    onUnlock = {},
                    onFocused = { prompts++ },
                    onResetVault = {},
                    focused = focused,
                ) {}
            }
        }
        compose.waitForIdle()
        assertEquals(0, prompts, "resumed without the window's focus: no prompt yet")

        focused = true
        compose.waitForIdle()
        assertEquals(1, prompts, "asked once the focus came")

        focused = false
        compose.waitForIdle()
        assertEquals(1, prompts, "losing the focus to the prompt asks nothing")
    }

    /** Unlocked, the gate shows its content and asks for nothing, focus or not. */
    @Test
    fun anUnlockedGateNeverAsks() {
        var prompts = 0
        compose.setContent {
            PoctosTheme {
                LockGate(
                    state = LockState.Unlocked,
                    softwareKeys = false,
                    onUnlock = {},
                    onFocused = { prompts++ },
                    onResetVault = {},
                    focused = true,
                ) {}
            }
        }
        compose.waitForIdle()
        assertEquals(0, prompts)
    }
}
