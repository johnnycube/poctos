package io.github.johnnycube.poctos.ui.activity

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.button_busy
import org.jetbrains.compose.resources.stringResource

/** Test tag of the spinner inside a busy button. */
const val BUTTON_PROGRESS_TAG: String = "button-progress"

/**
 * The content of a button that starts a request (Allow, Log in, Test connection, Add, Retry). While [busy] the caller
 * disables the button; after the activity delay ([rememberActivityShown]) the label gives way to a small spinner in the
 * label's colour. The label stays measured underneath, invisible, so the button keeps its exact size, and screen
 * readers still hear its name, now with "in progress".
 *
 * Pair it with [keptWhileBusy] on the button's colours, so a fast request does not flash the disabled look.
 */
@Composable
fun ButtonProgress(
    busy: Boolean,
    modifier: Modifier = Modifier,
    shown: Boolean = rememberActivityShown(busy),
    content: @Composable () -> Unit,
) {
    // Said from the first moment of the request, not after the spinner's delay: the button stays enabled while it
    // runs, so a screen reader has no other sign that a tap would do nothing.
    val busyText = stringResource(Res.string.button_busy)
    Box(modifier.semantics { if (busy) stateDescription = busyText }, contentAlignment = Alignment.Center) {
        Box(Modifier.alpha(if (shown) 0f else 1f)) { content() }
        if (shown) {
            ActivitySpinner(
                Modifier
                    .size(ButtonSpinnerSize)
                    .testTag(BUTTON_PROGRESS_TAG)
                    .semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate },
            )
        }
    }
}

/**
 * A busy button keeps its enabled colours: it takes no input while its request runs, but greying it out for a request
 * that answers in 100 ms would flash. Disabled for other reasons it keeps the normal disabled look.
 */
fun ButtonColors.keptWhileBusy(busy: Boolean): ButtonColors =
    if (busy) copy(disabledContainerColor = containerColor, disabledContentColor = contentColor) else this

/**
 * A small indeterminate ring for places too small for the bar, inside buttons first of all. It turns on the same frame
 * source as the bar, so screenshots pin it and reduced motion stops it as a static three-quarter ring.
 */
@Composable
fun ActivitySpinner(modifier: Modifier = Modifier, color: Color = LocalContentColor.current, strokeWidth: Dp = 2.dp) {
    val frames = rememberActivityPhase(running = true, periodMillis = ActivityFrames.SPINNER_PERIOD_MILLIS)
    Canvas(modifier) {
        val stroke = strokeWidth.toPx()
        val inset = stroke / 2
        val start = if (frames.static) -90f else ActivityFrames.spinnerStart(frames.phase)
        drawArc(
            color = color,
            startAngle = start,
            sweepAngle = ActivityFrames.SPINNER_SWEEP,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(size.width - stroke, size.height - stroke),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

private val ButtonSpinnerSize = 18.dp
