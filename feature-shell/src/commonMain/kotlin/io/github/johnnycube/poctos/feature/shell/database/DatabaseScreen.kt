package io.github.johnnycube.poctos.feature.shell.database

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.feature.shell.resources.Res
import io.github.johnnycube.poctos.feature.shell.resources.database_cancel
import io.github.johnnycube.poctos.feature.shell.resources.database_failed_lasting
import io.github.johnnycube.poctos.feature.shell.resources.database_failed_passing
import io.github.johnnycube.poctos.feature.shell.resources.database_failed_title
import io.github.johnnycube.poctos.feature.shell.resources.database_nothing_deleted
import io.github.johnnycube.poctos.feature.shell.resources.database_opening
import io.github.johnnycube.poctos.feature.shell.resources.database_start_over
import io.github.johnnycube.poctos.feature.shell.resources.database_start_over_body
import io.github.johnnycube.poctos.feature.shell.resources.database_start_over_title
import io.github.johnnycube.poctos.feature.shell.resources.database_try_again
import io.github.johnnycube.poctos.feature.shell.resources.home_list_lost
import io.github.johnnycube.poctos.ui.activity.ButtonProgress
import io.github.johnnycube.poctos.ui.chips.DestructiveButton
import io.github.johnnycube.poctos.ui.chips.PrimaryButton
import io.github.johnnycube.poctos.ui.chips.SecondaryButton
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.WayOutAndAct
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.keys.FocusMemory
import io.github.johnnycube.poctos.ui.keys.KeyHost
import io.github.johnnycube.poctos.ui.keys.KeyPane
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.keys.focusAfter
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.readByKeys
import io.github.johnnycube.poctos.ui.keys.rememberFocusMemory
import io.github.johnnycube.poctos.ui.keys.screenTitle
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/**
 * [mayPass] is what the last try said: null before any failed, true when the next one can work as it is, false when the
 * database itself is what cannot be read. Only then is there a way to start over, behind a question ([asking]), and not
 * while a try runs ([opening]). A device with [softwareKeys] only gets neither that nor another try, as no database opens there.
 * [listLost]: the old list went with its key before this failure.
 */
@Immutable
data class DatabaseScreenState(
    val mayPass: Boolean? = null,
    val softwareKeys: Boolean = false,
    val opening: Boolean = false,
    val asking: Boolean = false,
    val listLost: Boolean = false,
) {
    val mayStartOver: Boolean get() = mayPass == false && !softwareKeys
}

sealed interface DatabaseIntent {
    data object TryAgain : DatabaseIntent

    data object AskToStartOver : DatabaseIntent

    data object KeepAll : DatabaseIntent

    /** Confirmed: delete every cluster, the keys and the log of the writes. */
    data object StartOver : DatabaseIntent
}

object DatabaseTags {
    const val SCREEN = "database-screen"
    const val TRY_AGAIN = "database-try-again"
    const val START_OVER = "database-start-over"
    const val CONFIRM_START_OVER = "database-confirm-start-over"
}

/**
 * Between the unlock and the shell, while the encrypted database opens and when it does not, stateless. Opening takes a
 * moment too short to read, so it is named only when it takes longer.
 *
 * [memory] is the one of the whole app, so a turn or an unlock finds the focus and a screen reader where they were. It knows
 * this screen only once a try failed: the moment of opening before the shell must not count as a screen that was left.
 */
@Composable
fun DatabaseScreen(
    state: DatabaseScreenState,
    onIntent: (DatabaseIntent) -> Unit,
    modifier: Modifier = Modifier,
    memory: FocusMemory = rememberFocusMemory(),
) {
    val keys = remember(memory) { ScreenKeys(memory = memory) }
    KeyHost(
        keys,
        modifier.fillMaxSize().background(PoctosTheme.colors.canvas).testTag(DatabaseTags.SCREEN),
        screens = if (state.mayPass == null) emptyList() else listOf(DatabaseTags.SCREEN),
    ) {
        KeyPane(0, Modifier.fillMaxSize().safeDrawingPadding(), DatabaseTags.SCREEN) {
            val scroll = rememberScrollState()
            Column(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    // Without a button the text itself is what a keyboard comes to, or it could not scroll it.
                    .then(if (state.softwareKeys) Modifier.readByKeys(scroll) else Modifier)
                    .verticalScroll(scroll)
                    // Inside what scrolls, so that a swipe beside the text scrolls it too.
                    .wrapContentWidth()
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (state.mayPass == null) Opening() else Failed(state.mayPass, state, onIntent)
            }
        }
        if (state.asking && !state.opening && state.mayStartOver) StartOverQuestion(onIntent)
    }
}

@Composable
private fun Opening() {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(NAMED_AFTER_MILLIS)
        slow = true
    }
    if (slow) {
        Text(stringResource(Res.string.database_opening), style = MaterialTheme.typography.bodyMedium, color = PoctosTheme.colors.textMuted)
    }
}

@Composable
private fun Failed(mayPass: Boolean, state: DatabaseScreenState, onIntent: (DatabaseIntent) -> Unit) {
    val opening = state.opening
    Text(
        stringResource(Res.string.database_failed_title),
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.screenTitle(),
    )
    Text(
        when {
            state.softwareKeys -> failureText(TalosFailure.SoftwareKeysOnly)
            mayPass -> stringResource(Res.string.database_failed_passing)
            else -> stringResource(Res.string.database_failed_lasting)
        },
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    Text(
        stringResource(if (state.listLost) Res.string.home_list_lost else Res.string.database_nothing_deleted),
        style = MaterialTheme.typography.bodyMedium,
    )
    if (!state.softwareKeys) {
        PrimaryButton(
            onClick = { onIntent(DatabaseIntent.TryAgain) },
            busy = opening,
            modifier = Modifier.fillMaxWidth().focusPlace(DatabaseTags.TRY_AGAIN),
        ) { ButtonProgress(opening) { Text(stringResource(Res.string.database_try_again)) } }
    }
    if (state.mayStartOver) {
        SecondaryButton(
            onClick = { onIntent(DatabaseIntent.AskToStartOver) },
            enabled = !opening,
            modifier = Modifier.fillMaxWidth().focusPlace(DatabaseTags.START_OVER).focusAfter(state.asking),
        ) { Text(stringResource(Res.string.database_start_over)) }
    }
}

@Composable
private fun StartOverQuestion(onIntent: (DatabaseIntent) -> Unit) {
    Overlay(
        title = stringResource(Res.string.database_start_over_title),
        placement = OverlayPlacement.forPalette(LocalLayoutClass.current),
        onDismiss = { onIntent(DatabaseIntent.KeepAll) },
        // Over the whole window, whose edges the bars and the camera take part of.
        clear = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) {
        Text(
            stringResource(Res.string.database_start_over_body),
            style = MaterialTheme.typography.bodyMedium,
            color = PoctosTheme.colors.textMuted,
            modifier = Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 8.dp),
        )
        WayOutAndAct(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            out = { TextAction(stringResource(Res.string.database_cancel), onClick = { onIntent(DatabaseIntent.KeepAll) }) },
            act = {
                DestructiveButton(
                    onClick = { onIntent(DatabaseIntent.StartOver) },
                    modifier = Modifier.testTag(DatabaseTags.CONFIRM_START_OVER),
                ) { Text(stringResource(Res.string.database_start_over)) }
            },
        )
    }
}

private const val NAMED_AFTER_MILLIS = 500L
