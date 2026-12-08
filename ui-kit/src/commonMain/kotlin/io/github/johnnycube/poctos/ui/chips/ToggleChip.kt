package io.github.johnnycube.poctos.ui.chips

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme

/**
 * A choice that is on or off, such as "Every 30 s" or a log's "Follow": the label, and when on a check, the selected
 * tint and the accent edge. On is said by the check as well as by the fill, which alone is a tint of about 1.3:1.
 * [description] replaces the label for a screen reader where the short label needs more words; [state] adds a state
 * the selection does not say, such as "Paused" for a choice that is on but waits.
 */
@Composable
fun ToggleChip(
    selected: Boolean,
    label: String,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    state: String? = null,
) {
    val colors = PoctosTheme.colors
    FilterChip(
        selected = selected,
        onClick = { onToggle(!selected) },
        label = { Text(label) },
        leadingIcon = if (selected) {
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
            selected = selected,
            borderColor = colors.outline,
            // On the selected tint the outline falls to 2.2:1; a selection takes the accent for its edge (spec, "Contrast").
            selectedBorderColor = colors.accent,
            selectedBorderWidth = 1.dp,
        ),
        modifier = modifier
            .focusRing(colors.accent, PoctosShapes.control)
            .heightIn(min = Dimensions.MinTouchTarget)
            .semantics {
                if (description != null) contentDescription = description
                if (state != null) stateDescription = state
            },
    )
}
