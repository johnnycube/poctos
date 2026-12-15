package io.github.johnnycube.poctos.ui.input

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput

/**
 * A right click does what a long press does (spec, "Tablet requirements": right click for the action menu). Touch
 * has no secondary button, so this never fires on a phone and never competes with the long press.
 */
fun Modifier.onSecondaryClick(onClick: () -> Unit): Modifier = pointerInput(onClick) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                event.changes.forEach { it.consume() }
                onClick()
            }
        }
    }
}

/**
 * The tint a pointer brings to everything clickable, for a control that is not `clickable` (a hold to confirm, a link's
 * row). It only answers the pointer: nothing is said by it alone.
 */
@Composable
fun Modifier.hoverTint(): Modifier {
    val interactions = remember { MutableInteractionSource() }
    return hoverable(interactions).indication(interactions, LocalIndication.current)
}
