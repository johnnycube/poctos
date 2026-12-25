package io.github.johnnycube.poctos.ui.chips

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme

/**
 * A setting in a screen's title, as "Every 30 s". Off it is an empty box and a muted label without an edge, so it weighs
 * less than the title and the action beside it; the box says that it can be turned on, and that it is not. On it looks as
 * every switched-on chip: the check in the box's place, the selected tint and the accent edge.
 *
 * Both forms take the same room, so nothing beside it moves with a tap. The form is lower than the touch target, which
 * has its 48 dp. [description] is all a screen reader and Voice Access know of it, so it begins with the label and goes on with
 * what it does; [state] adds a state the selection does not say, such as "Paused" for a choice that is on but waits.
 */
@Composable
fun SettingToggle(
    selected: Boolean,
    label: String,
    onToggle: (Boolean) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    state: String? = null,
) {
    val colors = PoctosTheme.colors
    val interactions = remember { MutableInteractionSource() }
    Box(
        modifier
            .defaultMinSize(minWidth = Dimensions.MinTouchTarget, minHeight = Dimensions.MinTouchTarget)
            .focusRing(colors.accent, PoctosShapes.control, outset = 0.dp)
            // As Material's filter chip: a screen reader says the box and whether it is on.
            .selectable(
                selected = selected,
                interactionSource = interactions,
                // On the visible form below, which is smaller than the touch target.
                indication = null,
                role = Role.Checkbox,
                onClick = { onToggle(!selected) },
            )
            .semantics {
                contentDescription = description
                if (state != null) stateDescription = state
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = PoctosShapes.control,
            border = BorderStroke(1.dp, if (selected) colors.accent else Color.Transparent),
            color = if (selected) colors.selectedChip else Color.Transparent,
            contentColor = if (selected) colors.text else colors.textMuted,
            // The description says it all; the label would be said after it.
            modifier = Modifier.clearAndSetSemantics {},
        ) {
            Row(
                Modifier.indication(interactions, LocalIndication.current).heightIn(min = FormHeight).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(MarkSize.scaledLikeText()), contentAlignment = Alignment.Center) {
                    if (selected) {
                        Icon(PoctosIcons.Check, contentDescription = null, modifier = Modifier.size(MarkSize.scaledLikeText()))
                    } else {
                        Box(Modifier.size(BoxSize.scaledLikeText()).border(1.5.dp, colors.outline, PoctosShapes.mark))
                    }
                }
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Of Material's chips. */
private val FormHeight = 32.dp
private val MarkSize = 18.dp
private val BoxSize = 14.dp
