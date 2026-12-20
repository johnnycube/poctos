package io.github.johnnycube.poctos.ui.layout

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The text of a row with its action, such as Remove. The action sits beside the text while the text keeps at least
 * [minTextWidth] (scaled by the font size, so it is a number of characters rather than a width), and goes below the
 * text, at its start, when it would not. Beside a column squeezed to a few characters, a name or a sentence breaks
 * after every syllable at a large font size on a phone; below, it keeps the whole width.
 *
 * The text comes first in both placements, so a screen reader reads it before the action either way.
 */
@Composable
fun ActionBesideOrBelow(
    action: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    minTextWidth: Dp = MinTextWidth,
    gap: Dp = Gap,
    text: @Composable () -> Unit,
) {
    Layout(content = {
        text()
        action()
    }, modifier = modifier) { (textPart, actionPart), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placedAction = actionPart.measure(loose)
        val gapPx = gap.roundToPx()
        val beside = constraints.maxWidth - placedAction.width - gapPx
        if (beside >= (minTextWidth.toPx() * fontScale).roundToInt()) {
            val placedText = textPart.measure(loose.copy(minWidth = beside, maxWidth = beside))
            val height = maxOf(placedText.height, placedAction.height)
            layout(constraints.maxWidth, height) {
                val centre = Alignment.CenterVertically
                placedText.placeRelative(0, centre.align(placedText.height, height))
                placedAction.placeRelative(beside + gapPx, centre.align(placedAction.height, height))
            }
        } else {
            val placedText = textPart.measure(loose)
            layout(constraints.maxWidth, placedText.height + placedAction.height) {
                placedText.placeRelative(0, 0)
                placedAction.placeRelative(0, placedText.height)
            }
        }
    }
}

/** About sixteen characters of body text at the normal font size. */
private val MinTextWidth = 120.dp
private val Gap = 12.dp
