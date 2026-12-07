package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh
import io.github.johnnycube.poctos.feature.machines.resources.auto_refresh_description
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.failure.FailureAction
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * A screen's title with its actions. They share a line while the whole title fits beside the actions. A title that does
 * not, a long hostname on a phone, moves below them and takes the full width on as many lines as it needs: the actions
 * keep their place, and nothing of the name is cut.
 *
 * A screen reader goes by position, and would then read the actions before the heading they belong to. So the two are
 * one traversal group, and in it the title is a group of its own with the lower index: Compose sorts only groups and
 * what a screen reader can focus, an index on a plain box around the title would never be looked at. A test holds the
 * order of that sort for both placements; what TalkBack says on a device has not been tried.
 */
@Composable
fun TitleWithActions(title: @Composable () -> Unit, actions: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout(
        content = {
            Box(
                Modifier.semantics {
                    isTraversalGroup = true
                    traversalIndex = TITLE_FIRST
                },
            ) { title() }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TitleGap)) { actions() }
        },
        modifier = modifier.semantics { isTraversalGroup = true },
    ) { (titleBox, actionRow), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val inset = TitleInset.roundToPx()
        val actionsEnd = constraints.maxWidth - ActionsEndInset.roundToPx()
        val placedActions = actionRow.measure(loose)
        val beside = (actionsEnd - placedActions.width - TitleGap.roundToPx() - inset).coerceAtLeast(0)
        val fits = titleBox.maxIntrinsicWidth(constraints.maxHeight) <= beside
        val placedTitle = titleBox.measure(loose.copy(maxWidth = if (fits) beside else (constraints.maxWidth - 2 * inset).coerceAtLeast(0)))
        if (fits) {
            val height = maxOf(placedTitle.height, placedActions.height)
            layout(constraints.maxWidth, height) {
                // Centred the way a Row centres, to the pixel.
                val centre = Alignment.CenterVertically
                placedTitle.placeRelative(inset, centre.align(placedTitle.height, height))
                placedActions.placeRelative(actionsEnd - placedActions.width, centre.align(placedActions.height, height))
            }
        } else {
            layout(constraints.maxWidth, placedActions.height + placedTitle.height) {
                placedActions.placeRelative(actionsEnd - placedActions.width, 0)
                placedTitle.placeRelative(inset, placedActions.height)
            }
        }
    }
}

/** Before the actions, whose index is the default, 0. */
private const val TITLE_FIRST = -1f

private val TitleInset = 20.dp
private val TitleGap = 8.dp

/** An icon button brings its own margin inside its touch target. */
private val ActionsEndInset = 4.dp

/** How often a screen refreshes by itself while auto refresh is on and the screen is composed. */
val AutoRefreshPeriod: Duration = 30.seconds

/**
 * Refreshes every [AutoRefreshPeriod] while [enabled] and while the screen is in the composition: a locked app shows
 * the lock screen instead, so nothing polls a cluster behind it.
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

@Composable
fun AutoRefreshToggle(enabled: Boolean, onToggle: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    val description = stringResource(Res.string.auto_refresh_description)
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
            selectedBorderColor = colors.outline,
            selectedBorderWidth = 1.dp,
        ),
        modifier = modifier
            .focusRing(colors.accent, PoctosShapes.control)
            .heightIn(min = Dimensions.MinTouchTarget)
            .semantics { contentDescription = description },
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

/** The failure sentence with the failed glyph; for a row or a section that cannot answer. */
@Composable
fun FailureLine(failure: TalosFailure, modifier: Modifier = Modifier, maxLines: Int = 4) {
    val state = if (failure.isConnectivity) HealthState.UNKNOWN else HealthState.FAILED
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        StatusGlyph(state, Modifier.padding(top = 2.dp))
        UntrustedText(
            failureText(failure),
            style = MaterialTheme.typography.bodyMedium,
            color = PoctosTheme.colors.text,
            maxLines = maxLines,
            allowLineBreaks = true,
        )
    }
}
