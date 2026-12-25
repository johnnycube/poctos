package io.github.johnnycube.poctos.ui.chips

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.input.onSecondaryClick
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.tooltip.tooltip

/**
 * A context value: cluster or machine. A tap goes to where it can be changed; a long press or a right click, where a
 * screen offers one, is the second action. The touch target is 48dp high whatever the visible pill, and screen readers
 * get both actions by name.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContextChip(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    clickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
    border: Color = PoctosTheme.colors.outline,
    selected: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = PoctosTheme.colors
    val interactions = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = Dimensions.MinTouchTarget, minHeight = Dimensions.MinTouchTarget)
            .focusRing(colors.accent, PoctosShapes.control, outset = 0.dp)
            .combinedClickable(
                interactionSource = interactions,
                // On the visible chip below, whose form is smaller than the touch target.
                indication = null,
                onClickLabel = clickLabel,
                role = Role.Button,
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics { contentDescription = description }
            .then(if (onLongClick != null) Modifier.onSecondaryClick(onLongClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = PoctosShapes.control,
            border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.accent else border),
            color = if (selected) colors.selected else Color.Transparent,
            contentColor = colors.text,
            // The chip's description says it all; the drawn text would only repeat it.
            modifier = Modifier.heightIn(min = 38.dp).clearAndSetSemantics {},
        ) {
            Row(
                modifier = Modifier.indication(interactions, LocalIndication.current).padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}

/**
 * The mark of a text action ("Cancel", "Start over", "Show all"). It is ink, so no colour tells an action from a label;
 * the line does. It is drawn at the bottom of the label's line box, clear of the descenders, which a text
 * decoration would cut through.
 */
fun Modifier.actionUnderline(color: Color): Modifier = drawBehind {
    val stroke = 1.dp.toPx()
    drawRect(color, topLeft = Offset(0f, size.height - stroke), size = Size(size.width, stroke))
}

/**
 * A square icon button with a 48dp target. A pointer on it or the keyboard focus shows [description] as its tooltip.
 * [spoken] says more to a screen reader where two such buttons can be on one screen, as "Refresh talos-worker-2"; it
 * contains the words of [description], which voice control asks for. The icon grows with the font as far as the target has room.
 */
@Composable
fun IconAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = PoctosTheme.colors.text,
    size: Dp = Dimensions.MinTouchTarget,
    spoken: String = description,
) {
    val interactions = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .sizeIn(minWidth = Dimensions.MinTouchTarget, minHeight = Dimensions.MinTouchTarget)
            .size(size)
            .focusRing(PoctosTheme.colors.accent, PoctosShapes.control, outset = 0.dp)
            .clip(PoctosShapes.control)
            .clickable(
                interactionSource = interactions,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .tooltip(description, interactions)
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(minOf(22.dp.scaledLikeText(), size - 8.dp)))
    }
}
