package io.github.johnnycube.poctos.ui.tooltip

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

fun tooltipTag(text: String): String = "tooltip:$text"

/** Long enough that a pointer on its way across a button shows nothing. */
internal const val TOOLTIP_DELAY_MILLIS = 500L

internal class Tooltip(val text: String) {
    var anchor by mutableStateOf(Rect.Zero)
}

@Stable
internal class Tooltips {
    var shown by mutableStateOf<Tooltip?>(null)
}

internal val LocalTooltips = staticCompositionLocalOf<Tooltips?> { null }

/**
 * Draws the tooltip of the icon button under the pointer or with the keyboard focus, over [content] and in the window's
 * own layout, as `Overlay` does: no second window that a screen reader could announce or that needs a FLAG_SECURE of
 * its own. Material's `TooltipBox` opens one, and adds a long press and an announcement to the button, which already
 * says its description. A pointer goes through a tooltip to what is under it.
 */
@Composable
internal fun TooltipHost(content: @Composable () -> Unit) {
    val tooltips = remember { Tooltips() }
    CompositionLocalProvider(LocalTooltips provides tooltips) { content() }
    val shown = tooltips.shown ?: return
    val top = WindowInsets.statusBars
    var origin by remember { mutableStateOf(Offset.Zero) }
    Layout(
        content = { TooltipLabel(shown.text) },
        modifier = Modifier.onGloballyPositioned { origin = it.positionInRoot() },
    ) { measurables, constraints ->
        val label = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val anchor = shown.anchor.translate(-origin)
            val margin = Margin.roundToPx()
            val x = (anchor.center.x - label.width / 2f).roundToInt()
                .coerceIn(margin, (constraints.maxWidth - label.width - margin).coerceAtLeast(margin))
            // Above the button, where it covers nothing the button is about; below it at the top of the window.
            val above = anchor.top.roundToInt() - label.height - margin
            val y = if (above >= top.getTop(this@Layout)) above else anchor.bottom.roundToInt() + margin
            label.place(x, y)
        }
    }
}

/** Silent: the button says the same words as its description. */
@Composable
private fun TooltipLabel(text: String) {
    val colors = PoctosTheme.colors
    Box(
        Modifier
            .clearAndSetSemantics { testTag = tooltipTag(text) }
            .widthIn(max = MaxWidth)
            .background(colors.text, PoctosShapes.control)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) { Text(text, style = MaterialTheme.typography.labelMedium, color = colors.canvas) }
}

/**
 * Shows [text] while the pointer rests on the control of [source] or the keyboard focus is on it, until it is pressed.
 * Only for a button without a word of its own; a touch shows none.
 */
@Composable
internal fun Modifier.tooltip(text: String, source: InteractionSource): Modifier {
    val tooltips = LocalTooltips.current ?: return this
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val pressed by source.collectIsPressedAsState()
    val wanted = hovered || (focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard)
    val tooltip = remember(text) { Tooltip(text) }
    var used by remember { mutableStateOf(false) }
    LaunchedEffect(tooltip, wanted, pressed) {
        if (pressed) used = true
        if (!wanted) used = false
        if (wanted && !used) {
            delay(TOOLTIP_DELAY_MILLIS)
            tooltips.shown = tooltip
        } else if (tooltips.shown === tooltip) {
            tooltips.shown = null
        }
    }
    DisposableEffect(tooltips, tooltip) { onDispose { if (tooltips.shown === tooltip) tooltips.shown = null } }
    return onGloballyPositioned { tooltip.anchor = it.boundsInRoot() }
}

private val Margin = 4.dp
private val MaxWidth = 240.dp
