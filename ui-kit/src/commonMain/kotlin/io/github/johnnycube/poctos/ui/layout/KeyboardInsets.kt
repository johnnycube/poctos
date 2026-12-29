package io.github.johnnycube.poctos.ui.layout

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt

/**
 * Leaves out what the on-screen keyboard covers of this place, which may end above the window's lower edge: the dock is
 * below it, and the keyboard covers that first.
 *
 * Not `recalculateWindowInsets().imePadding()`: that measures what is inside only while it is placed, and a sheet whose
 * content grew later kept its old top and stood below the edge with its buttons (`OverlayPlaceTest`).
 *
 * [reachesBelowWindow]: for the content of a [ScrollAwayHeader], which in a short window ends below the window by what is
 * in view of the header. That part is left out too while the keyboard is open, so that the content ends above the keyboard
 * wherever the header stands. Only for what asks for it: elsewhere a place below the window is one that slides in or is
 * scrolled to, and needs no more room than the keyboard takes.
 */
@Composable
fun Modifier.aboveKeyboard(reachesBelowWindow: Boolean = false): Modifier {
    val keyboard = WindowInsets.ime
    var below by remember { mutableIntStateOf(0) }
    fun covered(open: Int, below: Int): Int = when {
        open == 0 -> 0
        reachesBelowWindow -> (open - below).coerceAtLeast(0)
        else -> (open - below.coerceAtLeast(0)).coerceAtLeast(0)
    }
    return onGloballyPositioned { below = it.heightBelow() }.layout { measurable, constraints ->
        val open = keyboard.getBottom(this)
        val covered = covered(open, below)
        val inside = measurable.measure(constraints.offset(vertical = -covered))
        layout(inside.width, constraints.constrainHeight(inside.height + covered)) {
            // What is below this place is known for the measuring only after the first frame, for the placing at once: a sheet
            // that opens over an open keyboard would stand a dock's height too high for that frame.
            val coveredHere = coordinates?.let { covered(open, it.heightBelow()) } ?: covered
            inside.place(0, covered - coveredHere)
        }
    }
}

/**
 * The on-screen keyboard is open in a window so low ([LowWindow]) that it leaves a few lines: what only names the screen gives
 * its place to them until the keyboard closes.
 */
@Composable
fun typingInLittleHeight(): Boolean {
    val density = LocalDensity.current
    val low = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } < LowWindow
    val keyboard = WindowInsets.ime
    // Derived, so that a keyboard sliding in does not compose the screen again in each frame.
    val open by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    return low && open
}

/** From the lower edge of this place to the window's; negative for a place that ends below the window. */
private fun LayoutCoordinates.heightBelow(): Int {
    val root = findRootCoordinates()
    val end = root.localPositionOf(this, Offset(0f, size.height.toFloat())).y
    return root.size.height - end.roundToInt()
}
