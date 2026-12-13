package io.github.johnnycube.poctos.app.lock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.johnnycube.poctos.app.security.rejectObscuredTouches
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockIntent
import io.github.johnnycube.poctos.feature.shell.lock.LockScreen
import io.github.johnnycube.poctos.feature.shell.lock.LockScreenState

/**
 * Shows [content] only while unlocked. While locked not even the composition of [content] exists, so nothing of a
 * cluster is drawn before unlock (pock8s security review, App lock 1), and a lock removes it at once.
 *
 * The look is the shell's [LockScreen]; the mechanism is [AppLock]. The gate adds what only Android has: the prompt
 * once the lock screen's window has the focus ([focused]), and taps refused while another app draws over the window.
 *
 * The prompt waits for the focus, not for the resume (pock8s's third device walk, S9, the same race in poctos's gate,
 * which asked at the resume). The activity's focus callback reads the clipboard first, so a sensitive copy whose clear
 * fell due while the app was away goes before anything else. The prompt takes the focus from the window; asked for at the
 * resume, it took it about a second later, and a main thread just unfrozen and still busy got the window's gain and loss
 * of the focus as one loss: the read never ran and the copy stayed under the prompt. Compose sees the focus in the same
 * callback, after the activity: asked from here, the prompt comes after the read. The window gets the focus back when
 * the device's lock screen goes away, which does not always resume the activity again; the prompt skipped behind the
 * lock screen comes then. A resume with the window's focus asks too; `AppLock.unlockOnResume` asks once per lock,
 * however many of these come. So in split screen or a freeform window a locked poctos asks only once its window is
 * tapped.
 */
@Composable
fun LockGate(
    state: LockState,
    softwareKeys: Boolean,
    onUnlock: () -> Unit,
    /** The window has the focus while the lock shows: the lock prompts once per lock (`AppLock.unlockOnResume`). */
    onFocused: () -> Unit,
    onResetVault: () -> Unit,
    focused: Boolean = LocalWindowInfo.current.isWindowFocused,
    content: @Composable () -> Unit,
) {
    if (state == LockState.Unlocked) {
        content()
    } else {
        LaunchedEffect(focused) { if (focused) onFocused() }
        // The screen-off lock composes this while the window may still have the focus; the ask above is refused then
        // (`AppLock`'s `canPrompt`: the screen is off) and the key stays true when the focus goes and comes back across
        // the stop, so no recomposition asks again. The resume asks then, but only with the focus, which the view has
        // only after the activity's focus callback, and so its read, ran.
        val view = LocalView.current
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (view.hasWindowFocus()) onFocused() }
        var obscured by remember { mutableStateOf(false) }
        LockScreen(
            state = lockScreenState(state, softwareKeys, obscured),
            onIntent = { intent ->
                when (intent) {
                    LockIntent.Unlock -> onUnlock()
                    LockIntent.ResetVault -> onResetVault()
                }
            },
            actionModifier = Modifier.rejectObscuredTouches { obscured = true },
        )
    }
}

/** What the lock screen shows for the lock's [state]. [softwareKeys]: the vault key is not in secure hardware. */
fun lockScreenState(state: LockState, softwareKeys: Boolean, obscured: Boolean = false): LockScreenState = when (state) {
    is LockState.Locked -> LockScreenState(failure = state.failure?.let(LockFailure::of), softwareKeys = softwareKeys, obscured = obscured)
    LockState.Unlocking -> LockScreenState(unlocking = true, softwareKeys = softwareKeys, obscured = obscured)
    LockState.Unlocked -> LockScreenState(softwareKeys = softwareKeys, obscured = obscured)
}
