package io.github.johnnycube.poctos.ui.layout

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt

/**
 * Leaves out what the on-screen keyboard covers of this place, which may end above the window's lower edge: the dock is
 * below it, and the keyboard covers that first.
 *
 * Not `recalculateWindowInsets().imePadding()`: that measures what is inside only while it is placed, and a sheet whose
 * content grew later kept its old top and stood below the edge with its buttons (`OverlayPlaceTest`).
 */
@Composable
fun Modifier.aboveKeyboard(): Modifier {
    val keyboard = WindowInsets.ime
    var below by remember { mutableIntStateOf(0) }
    return onGloballyPositioned { below = it.heightBelow() }.layout { measurable, constraints ->
        val open = keyboard.getBottom(this)
        val covered = (open - below).coerceAtLeast(0)
        val inside = measurable.measure(constraints.offset(vertical = -covered))
        layout(inside.width, constraints.constrainHeight(inside.height + covered)) {
            // What is below this place is known for the measuring only after the first frame, for the placing at once: a sheet
            // that opens over an open keyboard would stand a dock's height too high for that frame.
            val coveredHere = coordinates?.let { (open - it.heightBelow()).coerceAtLeast(0) } ?: covered
            inside.place(0, covered - coveredHere)
        }
    }
}

/** From the lower edge of this place to the window's. */
private fun LayoutCoordinates.heightBelow(): Int {
    val root = findRootCoordinates()
    val end = root.localPositionOf(this, Offset(0f, size.height.toFloat())).y
    return (root.size.height - end.roundToInt()).coerceAtLeast(0)
}
