package io.github.johnnycube.poctos.feature.shell.lock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.shell.resources.Res
import io.github.johnnycube.poctos.feature.shell.resources.lock_body
import io.github.johnnycube.poctos.feature.shell.resources.lock_cannot_run_title
import io.github.johnnycube.poctos.feature.shell.resources.lock_failed
import io.github.johnnycube.poctos.feature.shell.resources.lock_failed_cancelled
import io.github.johnnycube.poctos.feature.shell.resources.lock_failed_damaged
import io.github.johnnycube.poctos.feature.shell.resources.lock_failed_file
import io.github.johnnycube.poctos.feature.shell.resources.lock_failed_invalidated
import io.github.johnnycube.poctos.feature.shell.resources.lock_failed_no_screen_lock
import io.github.johnnycube.poctos.feature.shell.resources.lock_failed_prompt_closed
import io.github.johnnycube.poctos.feature.shell.resources.lock_failed_reset
import io.github.johnnycube.poctos.feature.shell.resources.lock_failed_tries
import io.github.johnnycube.poctos.feature.shell.resources.lock_obscured
import io.github.johnnycube.poctos.feature.shell.resources.lock_reset_vault
import io.github.johnnycube.poctos.feature.shell.resources.lock_software_keys
import io.github.johnnycube.poctos.feature.shell.resources.lock_title
import io.github.johnnycube.poctos.feature.shell.resources.lock_unlock
import io.github.johnnycube.poctos.feature.shell.resources.lock_unlocking
import io.github.johnnycube.poctos.ui.chips.PrimaryButton
import io.github.johnnycube.poctos.ui.chips.SecondaryButton
import io.github.johnnycube.poctos.ui.chips.pressedOnlyWhereItStood
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.focusBackAfter
import io.github.johnnycube.poctos.ui.keys.readByKeys
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/**
 * Why the last unlock did not open the vault. Each has its own message, because each needs a different next step. Unlock is
 * the first button for all of them that another try can get over ([offersUnlock]); [offersReset] adds Reset vault below it.
 */
enum class LockFailure(val offersReset: Boolean, val offersUnlock: Boolean = true) {
    CANCELLED(offersReset = false),
    NO_SCREEN_LOCK(offersReset = false),
    TOO_MANY_TRIES(offersReset = false),
    PROMPT_CLOSED(offersReset = false),

    /** The file gave no answer. That says nothing about the vault, so it must not suggest a reset. */
    FILE_UNAVAILABLE(offersReset = false),

    /**
     * The device has no secure hardware for keys, and neither a try nor a reset gives it any. So the screen says why and offers
     * nothing. The lock still asks once each time poctos opens, which is a try for whoever wants one.
     */
    SOFTWARE_KEYS(offersReset = false, offersUnlock = false),
    KEY_INVALIDATED(offersReset = true),
    DAMAGED(offersReset = true),
    RESET_INCOMPLETE(offersReset = true),

    /** It may pass. If it never does, a reset is the only way back into the app. */
    FAILED(offersReset = true),
    ;

    companion object {
        /** The failure of `UnlockApp` as the lock screen tells it. */
        fun of(failure: TalosFailure): LockFailure = when (failure) {
            TalosFailure.AuthenticationCancelled -> CANCELLED
            TalosFailure.NoScreenLock -> NO_SCREEN_LOCK
            TalosFailure.TooManyTries -> TOO_MANY_TRIES
            TalosFailure.PromptClosed -> PROMPT_CLOSED
            TalosFailure.VaultFileUnavailable -> FILE_UNAVAILABLE
            TalosFailure.SoftwareKeysOnly -> SOFTWARE_KEYS
            TalosFailure.VaultKeyInvalidated -> KEY_INVALIDATED
            TalosFailure.VaultDamaged -> DAMAGED
            TalosFailure.ResetIncomplete -> RESET_INCOMPLETE
            else -> FAILED
        }
    }
}

/**
 * [softwareKeys] says the vault key is not in secure hardware, which only a debuggable build accepts (the emulator);
 * the screen then warns not to add real credentials. [obscured] says a tap was refused because another app drew over
 * the window.
 */
@Immutable
data class LockScreenState(
    val unlocking: Boolean = false,
    val failure: LockFailure? = null,
    val softwareKeys: Boolean = false,
    val obscured: Boolean = false,
) {
    val offersUnlock: Boolean get() = failure?.offersUnlock != false
}

sealed interface LockIntent {
    data object Unlock : LockIntent

    /** After a failure that [LockFailure.offersReset]: delete the clusters with their keys and the log of the writes, unlock anew. */
    data object ResetVault : LockIntent
}

object LockTags {
    const val SCREEN = "lock-screen"
    const val UNLOCK = "lock-unlock"
    const val RESET_VAULT = "lock-reset-vault"
}

/**
 * The app lock screen, stateless, as in pock8s. It shows nothing that came from a cluster: no names, no hosts, so a locked phone on a
 * desk gives nothing away. The mechanism (when to lock, the biometric
 * prompt, the vault) belongs to the app's lock; this is only the look and the intents.
 *
 * [actionModifier] goes on every button: the Android app passes its tapjacking defence there, which drops taps while
 * another app's window covers the screen.
 */
@Composable
fun LockScreen(
    state: LockScreenState,
    onIntent: (LockIntent) -> Unit,
    modifier: Modifier = Modifier,
    actionModifier: Modifier = Modifier,
) {
    val colors = PoctosTheme.colors
    Box(
        modifier.fillMaxSize().background(colors.canvas).safeDrawingPadding().testTag(LockTags.SCREEN),
        contentAlignment = Alignment.Center,
    ) {
        val scroll = rememberScrollState()
        Column(
            Modifier
                .fillMaxWidth()
                // Without a button the text itself is what a keyboard comes to, or it could not scroll it.
                .then(if (state.offersUnlock) Modifier else Modifier.readByKeys(scroll))
                .verticalScroll(scroll)
                // Inside what scrolls, so that a swipe beside the text scrolls it too.
                .wrapContentWidth()
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                // Inside what scrolls, which cuts at its edge: the focus ring is drawn outside the last button.
                .padding(horizontal = 32.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Surface(
                shape = PoctosShapes.container,
                color = colors.raised,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        PoctosIcons.Lock,
                        contentDescription = null,
                        tint = colors.text,
                        modifier = Modifier.size(minOf(30.dp.scaledLikeText(), 48.dp)),
                    )
                }
            }
            Text(
                stringResource(if (state.offersUnlock) Res.string.lock_title else Res.string.lock_cannot_run_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            // How to unlock, unless nothing unlocks here.
            if (state.offersUnlock) {
                Text(stringResource(Res.string.lock_body), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
            }
            state.failure?.let { failure ->
                Text(
                    when (failure) {
                        LockFailure.CANCELLED -> stringResource(Res.string.lock_failed_cancelled)
                        LockFailure.NO_SCREEN_LOCK -> stringResource(Res.string.lock_failed_no_screen_lock)
                        LockFailure.TOO_MANY_TRIES -> stringResource(Res.string.lock_failed_tries)
                        LockFailure.PROMPT_CLOSED -> stringResource(Res.string.lock_failed_prompt_closed)
                        LockFailure.FILE_UNAVAILABLE -> stringResource(Res.string.lock_failed_file)
                        LockFailure.SOFTWARE_KEYS -> failureText(TalosFailure.SoftwareKeysOnly)
                        LockFailure.KEY_INVALIDATED -> stringResource(Res.string.lock_failed_invalidated)
                        LockFailure.DAMAGED -> stringResource(Res.string.lock_failed_damaged)
                        LockFailure.RESET_INCOMPLETE -> stringResource(Res.string.lock_failed_reset)
                        LockFailure.FAILED -> stringResource(Res.string.lock_failed)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (failure == LockFailure.CANCELLED) colors.text else colors.status(HealthState.FAILED),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (state.obscured && state.offersUnlock) {
                Text(
                    stringResource(Res.string.lock_obscured),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.status(HealthState.FAILED),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (state.offersUnlock) UnlockButton(state.unlocking, onIntent, actionModifier)
            if (state.failure?.offersReset == true) {
                SecondaryButton(
                    onClick = { onIntent(LockIntent.ResetVault) },
                    enabled = !state.unlocking,
                    // The message above moves the buttons, so it can come where Unlock was: the second tap of a quick pair on
                    // that must not reset.
                    modifier = actionModifier
                        .pressedOnlyWhereItStood()
                        .fillMaxWidth()
                        .heightIn(min = Dimensions.MinTouchTarget + 4.dp)
                        .testTag(LockTags.RESET_VAULT),
                ) { Text(stringResource(Res.string.lock_reset_vault)) }
            }
            if (state.softwareKeys) SoftwareKeysWarning()
        }
    }
}

@Composable
private fun UnlockButton(unlocking: Boolean, onIntent: (LockIntent) -> Unit, actionModifier: Modifier) {
    val colors = PoctosTheme.colors
    PrimaryButton(
        onClick = { onIntent(LockIntent.Unlock) },
        enabled = !unlocking,
        modifier = actionModifier
            .fillMaxWidth()
            .heightIn(min = Dimensions.MinTouchTarget + 4.dp)
            .testTag(LockTags.UNLOCK)
            // Disabled while the prompt is up; after a cancelled one a keyboard is back on it.
            .focusBackAfter(unlocking),
    ) {
        if (unlocking) {
            // Still: behind the system's prompt nobody looks at it, and turning kept half a core busy for as long as that is open.
            CircularProgressIndicator(
                progress = { STILL_RING },
                modifier = Modifier.size(18.dp.scaledLikeText()).clearAndSetSemantics {},
                color = colors.textMuted,
                strokeWidth = 2.dp,
                trackColor = colors.line,
            )
            Text(stringResource(Res.string.lock_unlocking), modifier = Modifier.padding(start = 10.dp))
        } else {
            Icon(PoctosIcons.Key, contentDescription = null, modifier = Modifier.size(18.dp.scaledLikeText()))
            Text(stringResource(Res.string.lock_unlock), modifier = Modifier.padding(start = 10.dp))
        }
    }
}

/** Three quarters: a ring that is open says "not done", a whole one would look like a button. */
private const val STILL_RING = 0.75f

/** Debug builds on an emulator only: release builds refuse software keys, so they never show this. */
@Composable
private fun SoftwareKeysWarning() {
    val colors = PoctosTheme.colors
    val warning = colors.status(HealthState.WARNING)
    Surface(shape = MaterialTheme.shapes.small, color = colors.raised, border = BorderStroke(1.dp, warning)) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(PoctosIcons.Insecure, contentDescription = null, tint = warning, modifier = Modifier.size(18.dp.scaledLikeText()))
            Text(stringResource(Res.string.lock_software_keys), style = MaterialTheme.typography.bodySmall, color = colors.text)
        }
    }
}
