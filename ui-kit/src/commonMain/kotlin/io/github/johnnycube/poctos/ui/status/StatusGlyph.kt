package io.github.johnnycube.poctos.ui.status

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The six glyph shapes of the status language (spec, "Status language"). Distinct, so greyscale still reads. */
enum class StatusShape { CHECK_IN_CIRCLE, HALF_FILLED_CIRCLE, TRIANGLE, CROSS_IN_OCTAGON, PAUSE, QUESTION_IN_DIAMOND }

object StatusVocabulary {
    fun shapeOf(state: HealthState): StatusShape = when (state) {
        HealthState.HEALTHY -> StatusShape.CHECK_IN_CIRCLE
        HealthState.PROGRESSING -> StatusShape.HALF_FILLED_CIRCLE
        HealthState.WARNING -> StatusShape.TRIANGLE
        HealthState.FAILED -> StatusShape.CROSS_IN_OCTAGON
        HealthState.SUSPENDED -> StatusShape.PAUSE
        HealthState.UNKNOWN -> StatusShape.QUESTION_IN_DIAMOND
    }
}

/**
 * The glyph of a health state, drawn rather than taken from a font so it looks the same on every platform and never
 * falls back to an emoji. Decorative on its own: [StatusBadge] carries the word and the semantics.
 */
@Composable
fun StatusGlyph(state: HealthState, modifier: Modifier = Modifier, size: Dp = 16.dp.scaledLikeText()) {
    val colour = PoctosTheme.colors.status(state)
    val cutout = PoctosTheme.colors.surface
    Canvas(modifier.size(size)) {
        when (StatusVocabulary.shapeOf(state)) {
            StatusShape.CHECK_IN_CIRCLE -> checkInCircle(colour, cutout)
            StatusShape.HALF_FILLED_CIRCLE -> halfFilledCircle(colour)
            StatusShape.TRIANGLE -> triangle(colour, cutout)
            StatusShape.CROSS_IN_OCTAGON -> crossInOctagon(colour, cutout)
            StatusShape.PAUSE -> pause(colour)
            StatusShape.QUESTION_IN_DIAMOND -> questionInDiamond(colour)
        }
    }
}

private val DrawScope.unit: Float get() = size.minDimension / 16f

private fun DrawScope.mark(color: Color, path: Path, width: Float = 1.8f) =
    drawPath(path, color, style = Stroke(width = width * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))

private fun DrawScope.checkInCircle(color: Color, cutout: Color) {
    drawCircle(color, radius = 7.5f * unit)
    val check = Path().apply {
        moveTo(4.6f * unit, 8.3f * unit)
        lineTo(7f * unit, 10.6f * unit)
        lineTo(11.4f * unit, 5.6f * unit)
    }
    mark(cutout, check, width = 2f)
}

private fun DrawScope.halfFilledCircle(color: Color) {
    drawCircle(color, radius = 6.6f * unit, style = Stroke(1.8f * unit))
    drawArc(
        color,
        startAngle = 90f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(1.4f * unit, 1.4f * unit),
        size = Size(13.2f * unit, 13.2f * unit),
    )
}

private fun DrawScope.triangle(color: Color, cutout: Color) {
    val shape = Path().apply {
        moveTo(8f * unit, 0.8f * unit)
        lineTo(15.4f * unit, 14.6f * unit)
        lineTo(0.6f * unit, 14.6f * unit)
        close()
    }
    drawPath(shape, color)
    mark(
        cutout,
        Path().apply {
            moveTo(8f * unit, 5.6f * unit)
            lineTo(8f * unit, 9.6f * unit)
        },
        width = 2f,
    )
    drawCircle(cutout, radius = 1.15f * unit, center = Offset(8f * unit, 12.2f * unit))
}

private fun DrawScope.crossInOctagon(color: Color, cutout: Color) {
    val radius = 8.2f * unit
    val octagon = Path().apply {
        for (corner in 0 until 8) {
            val angle = PI / 8 + corner * PI / 4
            val point = Offset(center.x + (radius * cos(angle)).toFloat(), center.y + (radius * sin(angle)).toFloat())
            if (corner == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
        }
        close()
    }
    drawPath(octagon, color)
    mark(
        cutout,
        Path().apply {
            moveTo(5.4f * unit, 5.4f * unit)
            lineTo(10.6f * unit, 10.6f * unit)
        },
        width = 2f,
    )
    mark(
        cutout,
        Path().apply {
            moveTo(10.6f * unit, 5.4f * unit)
            lineTo(5.4f * unit, 10.6f * unit)
        },
        width = 2f,
    )
}

private fun DrawScope.pause(color: Color) {
    drawRoundRect(color, topLeft = Offset(3.2f * unit, 2f * unit), size = Size(3.4f * unit, 12f * unit), cornerRadius = cornerOf(1f))
    drawRoundRect(color, topLeft = Offset(9.4f * unit, 2f * unit), size = Size(3.4f * unit, 12f * unit), cornerRadius = cornerOf(1f))
}

private fun DrawScope.cornerOf(radius: Float) = CornerRadius(radius * unit, radius * unit)

private fun DrawScope.questionInDiamond(color: Color) {
    val diamond = Path().apply {
        moveTo(8f * unit, 0.9f * unit)
        lineTo(15.1f * unit, 8f * unit)
        lineTo(8f * unit, 15.1f * unit)
        lineTo(0.9f * unit, 8f * unit)
        close()
    }
    mark(color, diamond, width = 1.5f)
    val hook = Path().apply {
        moveTo(6.1f * unit, 6.4f * unit)
        cubicTo(6.1f * unit, 4.4f * unit, 9.9f * unit, 4.4f * unit, 9.9f * unit, 6.4f * unit)
        cubicTo(9.9f * unit, 7.8f * unit, 8f * unit, 7.9f * unit, 8f * unit, 9.4f * unit)
    }
    mark(color, hook, width = 1.6f)
    drawCircle(color, radius = 0.95f * unit, center = Offset(8f * unit, 11.4f * unit))
}
