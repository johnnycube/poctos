package io.github.johnnycube.poctos.ui.chips

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.unit.IntSize
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * In front of a button that cannot be taken back: a finger or a mouse presses it only once it has stood in its place for
 * [STANDS]. While the on-screen keyboard slides or a screen changes, the button can arrive under a finger that was on its
 * way to something else. Only the pointer is asked: a key, a switch and a screen reader press what has the focus, wherever
 * it stands.
 */
fun Modifier.pressedOnlyWhereItStood(): Modifier = this then StoodStillElement

private data object StoodStillElement : ModifierNodeElement<StoodStillNode>() {
    override fun create() = StoodStillNode()

    override fun update(node: StoodStillNode) = Unit
}

private class StoodStillNode : Modifier.Node(), GlobalPositionAwareModifierNode, PointerInputModifierNode {
    private var place: Rect? = null
    private var stands = false
    private var waiting: Job? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val now = coordinates.boundsInWindow()
        if (now == place) return
        place = now
        stands = false
        waiting?.cancel()
        waiting = coroutineScope.launch {
            delay(STANDS)
            stands = true
        }
    }

    override fun onDetach() {
        place = null
        stands = false
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        // Taken before the button sees it: the press then never began.
        if (pass == PointerEventPass.Initial && pointerEvent.type == PointerEventType.Press && !stands) {
            pointerEvent.changes.forEach { it.consume() }
        }
    }

    override fun onCancelPointerInput() = Unit
}

/** Longer than the way of a finger that is already on its way down, and than the steps of the keyboard's slide. */
private val STANDS = 300.milliseconds
