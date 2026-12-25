package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh_description
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh_paused
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh_paused_spoken
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh_paused_state
import io.github.johnnycube.poctos.feature.machines.resources.refresh
import io.github.johnnycube.poctos.feature.machines.resources.refresh_named
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.chips.SettingToggle
import io.github.johnnycube.poctos.ui.failure.FailureAction
import io.github.johnnycube.poctos.ui.failure.failureAdvice
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.spoken.spokenAs
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.text.EXPANDABLE_MAX_LENGTH
import io.github.johnnycube.poctos.ui.text.ExpandableUntrustedText
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** How often a screen refreshes by itself while auto refresh is on and the screen is composed. */
val AutoRefreshPeriod: Duration = 30.seconds

/**
 * Refreshes every [AutoRefreshPeriod] while [enabled] and while the screen is in the composition: a locked app shows
 * the lock screen instead, so the timer ends with the lock, and a refresh that races the lock starts nothing (the
 * ViewModels load through `WhileUnlocked`). [enabled] comes from the ViewModel, which outlives the lock, so after the
 * unlock the screen polls on as the user left it.
 */
@Composable
fun AutoRefresh(enabled: Boolean, onRefresh: () -> Unit) {
    val refresh = rememberUpdatedState(onRefresh)
    LaunchedEffect(enabled) {
        while (enabled) {
            delay(AutoRefreshPeriod)
            refresh.value()
        }
    }
}

/**
 * The "Every 30 s" setting. [paused] says that the choice is on but the screen does not ask now ([AutoRefreshPaused]):
 * it stays selected, as the choice is kept, and says "Paused" to a screen reader. [of] is what it refreshes, as for
 * [RefreshAction].
 */
@Composable
fun AutoRefreshToggle(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    of: String,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
) = SettingToggle(
    selected = enabled,
    label = stringResource(Res.string.auto_refresh),
    onToggle = onToggle,
    modifier = modifier,
    description = stringResource(Res.string.auto_refresh_description, of),
    state = if (paused) stringResource(Res.string.auto_refresh_paused_state) else null,
)

/**
 * Refresh, by hand. A tablet shows it for the list and for the machine beside it, so a screen reader hears [of] what:
 * "Refresh the machines", "Refresh talos-worker-1".
 */
@Composable
internal fun RefreshAction(of: String, tag: String, onRefresh: () -> Unit) = IconAction(
    PoctosIcons.Refresh,
    stringResource(Res.string.refresh),
    onRefresh,
    Modifier.focusPlace(tag),
    spoken = stringResource(Res.string.refresh_named, of),
)

/**
 * The line that says "Every 30 s" waits: the choice is on, but the screen stopped asking because its last answer was a
 * failure that asking again would only repeat. Nothing is paused silently; a refresh that gets an answer resumes it.
 */
@Composable
fun AutoRefreshPaused(modifier: Modifier = Modifier) {
    Text(
        stringResource(Res.string.auto_refresh_paused),
        style = MaterialTheme.typography.bodySmall,
        color = PoctosTheme.colors.textMuted,
        modifier = modifier.spokenAs(stringResource(Res.string.auto_refresh_paused_spoken)),
    )
}

/**
 * A failure in place of what it stopped: the sentence, with the server's words as untrusted text, and the one action
 * that can help. Never hidden and never folded into another part's failure.
 */
@Composable
fun FailureBlock(
    failure: TalosFailure,
    onRetry: () -> Unit,
    onResolve: () -> Unit,
    modifier: Modifier = Modifier,
    retrying: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FailureLine(failure, text = failureAdvice(failure))
        FailureAction(failure, onRetry = onRetry, onResolve = onResolve, retrying = retrying)
    }
}

/** A text folded to [lines]; [of] is what its "Show all" belongs to, for a screen reader: "the failure of talos-worker-1". */
class Folded(val lines: Int, val of: String)

/**
 * The failure sentence with the failed glyph; for a screen, a section or a row that cannot answer. It is shown whole,
 * at any font size, unless it is [folded]: then, for a row with little room, it folds to that many lines and offers
 * "Show all". Whole means past [UntrustedText]'s usual 256 code points: the gateway lets 300 characters of
 * a server's message through, and the sentence around it adds more; the end of an x509 chain says what to fix.
 * [text] is the failure in the words that fit the place.
 */
@Composable
fun FailureLine(
    failure: TalosFailure,
    modifier: Modifier = Modifier,
    folded: Folded? = null,
    text: String = failureText(failure),
) {
    val state = if (failure.gaveNoAnswer) HealthState.UNKNOWN else HealthState.FAILED
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        StatusGlyph(state, Modifier.padding(top = 2.dp))
        val style = MaterialTheme.typography.bodyMedium
        if (folded == null) {
            UntrustedText(
                text,
                style = style,
                color = PoctosTheme.colors.text,
                maxLines = Int.MAX_VALUE,
                allowLineBreaks = true,
                maxLength = EXPANDABLE_MAX_LENGTH,
            )
        } else {
            ExpandableUntrustedText(text, folded.lines, folded.of, style = style, color = PoctosTheme.colors.text)
        }
    }
}
