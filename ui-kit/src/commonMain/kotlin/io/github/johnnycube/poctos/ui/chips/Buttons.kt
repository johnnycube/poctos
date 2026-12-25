package io.github.johnnycube.poctos.ui.chips

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.ui.activity.keptWhileBusy
import io.github.johnnycube.poctos.ui.keys.LocalScreenKeys
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme

/*
 * The buttons of poctos, one per rank. The rank is said by form, from the quietest up; petrol, the
 * accent, only adds to the form of the primary one:
 *
 * - [TextAction]: an underlined label, for a stand-alone action beside or under the content (Add cluster, Start over,
 *   Cancel in a dialog's footer).
 * - [RowAction]: an action inside a row or a part of a screen (Remove, Retry). An outlined slab with the control edge,
 *   never underlined: a row is itself a target, and the edge shows where the inner target starts.
 * - [SecondaryButton]: the same outlined slab at full size, beside a primary action (Paste from clipboard).
 * - [PrimaryButton]: the one primary action of a screen. The edge in petrol, a thin tint of it inside and a semibold
 *   label. A filled slab was the loudest thing on the screen, louder than any status; this reads as
 *   the first action and stays quiet.
 * - [DestructiveButton]: the confirmation of an act that cannot be undone, filled with the failed colour. It is the one
 *   slab left, and only ever in a question the user asked for.
 *
 * Every one keeps a 48 dp touch target and shows the focus ring.
 */

/** The one primary action of a screen. [busy] keeps its look while its request runs (see `keptWhileBusy`). */
@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = PoctosTheme.colors
    val live = enabled || busy
    OutlinedButton(
        // As every busy button: it keeps the focus while its request runs, and takes no second press.
        onClick = { if (!busy) onClick() },
        modifier = modifier.focusRing(colors.accent, PoctosShapes.control).heightIn(min = Dimensions.MinTouchTarget),
        enabled = enabled,
        shape = PoctosShapes.control,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.primaryFill,
            contentColor = colors.text,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = colors.text.copy(alpha = DISABLED_ALPHA),
        ).keptWhileBusy(busy),
        border = BorderStroke(1.dp, if (live) colors.accent else colors.text.copy(alpha = DISABLED_EDGE_ALPHA)),
    ) { ProvideTextStyle(LocalTextStyle.current.copy(fontWeight = FontWeight.SemiBold)) { content() } }
}

/** A full-size action beside a primary one: the control edge, the label in the text colour. */
@Composable
fun SecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) = Outlined(onClick, modifier.heightIn(min = Dimensions.MinTouchTarget), enabled, busy, PoctosTheme.colors.text, content)

/**
 * An action inside a row or a part of a screen. Smaller than [SecondaryButton] (Material's 40 dp, inside the 48 dp touch
 * target Material adds), with the same edge, so it is found by its form and not by colour. [label] is the text colour;
 * pass the muted one where the action must not compete with the row's content.
 */
@Composable
fun RowAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    label: Color = PoctosTheme.colors.text,
    content: @Composable RowScope.() -> Unit,
) = Outlined(onClick, modifier, enabled, busy, label, content)

@Composable
private fun Outlined(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    busy: Boolean,
    label: Color,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = PoctosTheme.colors
    OutlinedButton(
        // A busy button stays enabled, so a keyboard focus on it is kept while its request runs, and takes no tap.
        onClick = { if (!busy) onClick() },
        modifier = modifier.focusRing(colors.accent, PoctosShapes.control),
        enabled = enabled,
        shape = PoctosShapes.control,
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = label,
            disabledContentColor = colors.text.copy(alpha = DISABLED_ALPHA),
        ).keptWhileBusy(busy),
        border = BorderStroke(1.dp, if (enabled || busy) colors.outline else colors.text.copy(alpha = DISABLED_EDGE_ALPHA)),
        content = content,
    )
}

/**
 * A stand-alone text action: its label is underlined, because it is ink like the text around it, and only the line tells
 * an action from a label. Never inside a row or a list; use [RowAction] there. [text] is underlined; an icon may lead it,
 * or follow it when it says the state of the label, as a sort's direction does.
 *
 * An action whose label changes (Manage and Done) passes every label it can show as [reserve]: it then always takes the
 * room of the widest, so nothing beside it moves when the label changes. The reserved labels are invisible and silent.
 */
@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: @Composable (() -> Unit)? = null,
    reserve: List<String> = emptyList(),
    trailing: @Composable (() -> Unit)? = null,
    spoken: String? = null,
) {
    val colors = PoctosTheme.colors
    TextButton(
        onClick = onClick,
        modifier = modifier
            .focusRing(colors.accent, PoctosShapes.control)
            .heightIn(min = Dimensions.MinTouchTarget)
            .semantics { if (spoken != null) contentDescription = spoken },
        enabled = enabled,
        shape = PoctosShapes.control,
        colors = ButtonDefaults.textButtonColors(contentColor = colors.text),
    ) {
        leading?.invoke()
        val color = if (enabled) colors.text else colors.text.copy(alpha = DISABLED_ALPHA)
        Box(contentAlignment = Alignment.Center) {
            reserve.forEach { Text(it, Modifier.alpha(0f).clearAndSetSemantics {}) }
            Text(text, Modifier.actionUnderline(color).then(if (spoken != null) Modifier.clearAndSetSemantics {} else Modifier))
        }
        trailing?.invoke()
    }
}

/**
 * Confirms an act that cannot be undone, inside the question that asks for it.
 *
 * A key press that Android took away (the window lost the focus under it) confirms nothing. Its canceled release is taken
 * here, before the button, as Compose clicks on it like on any other; the next whole press confirms. A finger presses it
 * only once it stood in its place for a moment ([pressedOnlyWhereItStood]).
 */
@Composable
fun DestructiveButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = PoctosTheme.colors
    val keys = LocalScreenKeys.current
    Button(
        onClick = onClick,
        modifier = modifier
            .onPreviewKeyEvent { keys?.takenAway(it) == true }
            .pressedOnlyWhereItStood()
            .focusRing(colors.accent, PoctosShapes.control)
            .heightIn(min = Dimensions.MinTouchTarget),
        enabled = enabled,
        shape = PoctosShapes.control,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.status(HealthState.FAILED),
            contentColor = colors.onFailed,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = colors.text.copy(alpha = DISABLED_ALPHA),
        ),
        content = content,
    )
}

/** Material's alpha for disabled content: an inactive control is exempt from the contrast minimum (WCAG 1.4.3). */
private const val DISABLED_ALPHA = 0.38f
private const val DISABLED_EDGE_ALPHA = 0.12f
