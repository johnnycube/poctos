package io.github.johnnycube.poctos.ui.status

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.status_failed
import io.github.johnnycube.poctos.ui.resources.status_healthy
import io.github.johnnycube.poctos.ui.resources.status_progressing
import io.github.johnnycube.poctos.ui.resources.status_suspended
import io.github.johnnycube.poctos.ui.resources.status_unknown
import io.github.johnnycube.poctos.ui.resources.status_warning
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The word of a state when no reason is known: Ready, Progressing, Warning, Failed, Suspended, Unknown. */
@Composable
fun statusWord(state: HealthState): String = stringResource(statusWordResource(state))

private fun statusWordResource(state: HealthState): StringResource = when (state) {
    HealthState.HEALTHY -> Res.string.status_healthy
    HealthState.PROGRESSING -> Res.string.status_progressing
    HealthState.WARNING -> Res.string.status_warning
    HealthState.FAILED -> Res.string.status_failed
    HealthState.SUSPENDED -> Res.string.status_suspended
    HealthState.UNKNOWN -> Res.string.status_unknown
}

/**
 * Glyph and word, never colour alone (CONTRIBUTING.md). [reason] comes from the cluster (`CrashLoopBackOff`,
 * `ProgressDeadlineExceeded`), so it is drawn through [UntrustedText]; without one the state's own word is shown. The
 * state word is always the semantic state, so a screen reader hears "Failed" even when the row shows the reason.
 *
 * The reason keeps one line where it is a row's second line ([detailLines]); a narrow table cell passes more
 * [reasonLines], so the reason wraps in its column instead of being cut.
 */
@Composable
fun StatusBadge(
    state: HealthState,
    modifier: Modifier = Modifier,
    reason: String? = null,
    style: TextStyle = MaterialTheme.typography.labelMedium,
    reasonLines: Int = detailLines(),
) {
    val word = statusWord(state)
    Row(
        // Without a reason the word is the text already; said as the state too it would be heard twice.
        modifier = modifier.semantics(mergeDescendants = true) { if (!reason.isNullOrBlank()) stateDescription = word },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusGlyph(state)
        if (reason.isNullOrBlank()) {
            Text(word, style = style, color = PoctosTheme.colors.text)
        } else {
            UntrustedText(reason, style = style, color = PoctosTheme.colors.text, maxLines = reasonLines)
        }
    }
}
