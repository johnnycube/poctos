package io.github.johnnycube.poctos.ui.layout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.theme.Dimensions

/**
 * A screen's title with its actions. They share a line while the whole title fits beside the actions. A title that does
 * not, a long hostname on a phone or any title at a large font size, moves below them and takes the full width: the
 * actions keep their place. This layout cuts nothing, but the title draws as many lines as it allows; a title that
 * must stay whole is drawn without a line limit.
 *
 * [below] is the line under the title, as a machine's address, over the full width.
 *
 * With a [note], nothing below the title moves when the note comes. Where it fits under the title beside the actions, whose
 * height is there anyway, the title makes room for it; else it ends the header with a line of its own, kept free while there
 * is nothing to say: there a free line looks like room, and between the title and [below] like something missing.
 *
 * A screen reader goes by position, and would then read the actions before the heading they belong to. So the two are
 * one traversal group, and in it the title is a group of its own with the lower index: Compose sorts only groups and
 * what a screen reader can focus, an index on a plain box around the title would never be looked at. A test holds the
 * order of that sort for both placements; what TalkBack says on a device has not been tried.
 */
@Composable
fun TitleWithActions(
    title: @Composable () -> Unit,
    actions: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    actionsEndInset: Dp = IconActionEndInset,
    below: @Composable () -> Unit = {},
    note: TitleNote? = null,
) {
    Layout(
        content = {
            Box(
                Modifier.semantics {
                    isTraversalGroup = true
                    traversalIndex = TITLE_FIRST
                },
            ) { title() }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TitleGap)) { actions() }
            Box(
                Modifier.semantics {
                    isTraversalGroup = true
                    traversalIndex = NOTE_SECOND
                },
            ) { note?.content?.invoke() }
            Box { below() }
        },
        modifier = modifier.semantics { isTraversalGroup = true },
    ) { (titleBox, actionRow, noteBox, belowBox), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val inset = TitleInset.roundToPx()
        val actionsEnd = constraints.maxWidth - actionsEndInset.roundToPx()
        val placedActions = actionRow.measure(loose)
        val beside = (actionsEnd - placedActions.width - TitleGap.roundToPx() - inset).coerceAtLeast(0)
        val fits = titleBox.maxIntrinsicWidth(constraints.maxHeight) <= beside
        val placedTitle = titleBox.measure(loose.copy(maxWidth = if (fits) beside else (constraints.maxWidth - 2 * inset).coerceAtLeast(0)))
        val placedBelow = belowBox.measure(loose)
        val placedNote = noteBox.measure(loose.copy(maxWidth = (constraints.maxWidth - 2 * inset).coerceAtLeast(0)))
        val noteFits = fits && placedNote.width <= beside && placedTitle.height + placedNote.height <= placedActions.height
        if (fits && noteFits && note?.shown == true) {
            layout(constraints.maxWidth, placedActions.height + placedBelow.height) {
                val top = Alignment.CenterVertically.align(placedTitle.height + placedNote.height, placedActions.height)
                placedTitle.placeRelative(inset, top)
                placedNote.placeRelative(inset, top + placedTitle.height)
                placedActions.placeRelative(actionsEnd - placedActions.width, 0)
                placedBelow.placeRelative(0, placedActions.height)
            }
        } else if (fits) {
            val height = maxOf(placedTitle.height, placedActions.height)
            layout(constraints.maxWidth, height + placedBelow.height + if (noteFits) 0 else placedNote.height) {
                // Centred the way a Row centres, to the pixel.
                val centre = Alignment.CenterVertically
                placedTitle.placeRelative(inset, centre.align(placedTitle.height, height))
                placedActions.placeRelative(actionsEnd - placedActions.width, centre.align(placedActions.height, height))
                placedBelow.placeRelative(0, height)
                if (!noteFits) placedNote.placeRelative(inset, height + placedBelow.height)
            }
        } else {
            layout(constraints.maxWidth, placedActions.height + placedTitle.height + placedBelow.height + placedNote.height) {
                // First, though it stands below: Tab goes in the order of placing, and from the title on to the actions.
                placedTitle.placeRelative(inset, placedActions.height)
                placedActions.placeRelative(actionsEnd - placedActions.width, 0)
                placedBelow.placeRelative(0, placedActions.height + placedTitle.height)
                placedNote.placeRelative(inset, placedActions.height + placedTitle.height + placedBelow.height)
            }
        }
    }
}

/** A line under a title that comes and goes. [content] has the same size whether it is [shown] or not. */
class TitleNote(val shown: Boolean, val content: @Composable () -> Unit)

/** Before the actions, whose index is the default, 0. */
private const val TITLE_FIRST = -1f
private const val NOTE_SECOND = -0.5f

private val TitleInset = Dimensions.ScreenInset
private val TitleGap = 8.dp

/** An icon button brings its own margin inside its touch target. */
private val IconActionEndInset = 4.dp
