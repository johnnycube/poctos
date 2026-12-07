package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh_description
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh_paused
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh_paused_state
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.failure.FailureAction
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.text.EXPANDABLE_MAX_LENGTH
import io.github.johnnycube.poctos.ui.text.ExpandableUntrustedText
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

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
 * The "Every 30 s" chip. [paused] says that the choice is on but the screen does not ask now ([AutoRefreshPaused]):
 * the chip stays selected, as the choice is kept, and says "Paused" to a screen reader.
 */
@Composable
fun AutoRefreshToggle(enabled: Boolean, onToggle: (Boolean) -> Unit, modifier: Modifier = Modifier, paused: Boolean = false) {
    val colors = PoctosTheme.colors
    val description = stringResource(Res.string.auto_refresh_description)
    val pausedState = stringResource(Res.string.auto_refresh_paused_state)
    FilterChip(
        selected = enabled,
        onClick = { onToggle(!enabled) },
        label = { Text(stringResource(Res.string.auto_refresh)) },
        // On is said by the check as well as by the fill: the fill alone is a tint of about 1.3:1.
        leadingIcon = if (enabled) {
            { Icon(PoctosIcons.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else {
            null
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = colors.selectedChip,
            selectedLabelColor = colors.text,
            selectedLeadingIconColor = colors.text,
            labelColor = colors.textMuted,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = enabled,
            borderColor = colors.outline,
            // On the selected tint the outline falls to 2.2:1; a selection takes the accent for its edge (spec, "Contrast").
            selectedBorderColor = colors.accent,
            selectedBorderWidth = 1.dp,
        ),
        modifier = modifier
            .focusRing(colors.accent, PoctosShapes.control)
            .heightIn(min = Dimensions.MinTouchTarget)
            .semantics {
                contentDescription = description
                if (paused) stateDescription = pausedState
            },
    )
}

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
        modifier = modifier,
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
        FailureLine(failure)
        FailureAction(failure, onRetry = onRetry, onResolve = onResolve, retrying = retrying)
    }
}

/**
 * The failure sentence with the failed glyph; for a screen, a section or a row that cannot answer. It is shown whole,
 * at any font size, unless [collapsedLines] is given: then, for a row with little room, it folds to that many lines
 * and offers "Show all". Whole means past [UntrustedText]'s usual 256 code points: the gateway lets 300 characters of
 * a server's message through, and the sentence around it adds more; the end of an x509 chain says what to fix.
 */
@Composable
fun FailureLine(failure: TalosFailure, modifier: Modifier = Modifier, collapsedLines: Int? = null) {
    val state = if (failure.isConnectivity) HealthState.UNKNOWN else HealthState.FAILED
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        StatusGlyph(state, Modifier.padding(top = 2.dp))
        val text = failureText(failure)
        val style = MaterialTheme.typography.bodyMedium
        if (collapsedLines == null) {
            UntrustedText(
                text,
                style = style,
                color = PoctosTheme.colors.text,
                maxLines = Int.MAX_VALUE,
                allowLineBreaks = true,
                maxLength = EXPANDABLE_MAX_LENGTH,
            )
        } else {
            ExpandableUntrustedText(text, collapsedLines, style = style, color = PoctosTheme.colors.text)
        }
    }
}
