package io.github.johnnycube.poctos.ui.chips

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * The columns of the two answers to a question whose one answer cannot be taken back: the way out at the start, the act at
 * the end, never above each other. A sheet moves up and down with the on-screen keyboard, a scroll or the window's height,
 * and where the two stood above each other the act came to stand where the way out was a moment before. The columns
 * depend on the width and the labels alone, so at no height does one reach into the other's.
 *
 * [out] and [act] are the widths; what is left over is before the way out, so both stand at the end of the line. Where the
 * labels do not fit beside each other they wrap, the way out first, as the act names the machine.
 */
internal class AnswerColumns private constructor(val width: Int, val gap: Int, val out: Int, val act: Int) {
    val actX: Int get() = width - act
    val outX: Int get() = actX - gap - out

    companion object {
        fun of(width: Int, gap: Int, out: IntrinsicMeasurable, act: IntrinsicMeasurable): AnswerColumns {
            val room = (width - gap).coerceAtLeast(0)
            val actWhole = act.maxIntrinsicWidth(Constraints.Infinity)
            val outWhole = out.maxIntrinsicWidth(Constraints.Infinity)
            if (outWhole + actWhole <= room) return AnswerColumns(width, gap, outWhole, actWhole)
            val outLeast = out.minIntrinsicWidth(Constraints.Infinity).coerceAtMost(room / 2)
            val outWidth = (room - actWhole).coerceIn(outLeast, outWhole.coerceAtLeast(outLeast))
            return AnswerColumns(width, gap, outWidth, (room - outWidth).coerceAtMost(actWhole))
        }
    }
}

/** The [out] and the [act] of a question in their [AnswerColumns], at the end of one line. */
@Composable
fun WayOutAndAct(out: @Composable () -> Unit, act: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout(
        content = {
            Box(propagateMinConstraints = true) { out() }
            Box(propagateMinConstraints = true) { act() }
        },
        modifier = modifier.fillMaxWidth(),
    ) { (outPart, actPart), constraints ->
        val columns = AnswerColumns.of(constraints.maxWidth, AnswerGap.roundToPx(), outPart, actPart)
        val outPlaced = outPart.measure(Constraints.fixedWidth(columns.out))
        val actPlaced = actPart.measure(Constraints.fixedWidth(columns.act))
        val line = maxOf(outPlaced.height, actPlaced.height)
        layout(columns.width, line) {
            outPlaced.placeRelative(columns.outX, (line - outPlaced.height) / 2)
            actPlaced.placeRelative(columns.actX, (line - actPlaced.height) / 2)
        }
    }
}

internal val AnswerGap = 8.dp
