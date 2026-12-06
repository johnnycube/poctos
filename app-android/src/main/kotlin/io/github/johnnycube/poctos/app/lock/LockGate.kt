package io.github.johnnycube.poctos.app.lock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
 * when the lock screen comes to the front, and taps refused while another app draws over the window.
 */
@Composable
fun LockGate(
    state: LockState,
    softwareKeys: Boolean,
    onUnlock: () -> Unit,
    onResume: () -> Unit,
    onResetVault: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (state == LockState.Unlocked) {
        content()
    } else {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { onResume() }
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
