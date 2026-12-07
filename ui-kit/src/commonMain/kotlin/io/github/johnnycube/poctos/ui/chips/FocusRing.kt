package io.github.johnnycube.poctos.ui.chips

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A ring in [color] around a control while it has the keyboard focus. Material's own focus mark is a state layer of
 * the content colour at 10 %, about 1.2:1 against the ground; the ring is the accent ink at 3:1 and more in every
 * theme, and it has a shape, so it does not rest on colour.
 *
 * Put it right in front of the control's focus target: the `modifier` of a Material button, or before `clickable`.
 * The ring is [FocusRingWidth] wide and its outer edge lies [outset] outside the bounds: controls keep a gap between
 * their own edge and the ring; rows, which meet their neighbours, pass 0 dp and draw the ring inside.
 */
fun Modifier.focusRing(color: Color, shape: Shape, outset: Dp = FocusRingOutset): Modifier = this then FocusRingElement(color, shape, outset)

/** Width of the focus ring. */
val FocusRingWidth: Dp = 2.dp

/** Default distance of the ring's outer edge from a control: a 2 dp gap, then the 2 dp ring. */
val FocusRingOutset: Dp = 4.dp

private data class FocusRingElement(val color: Color, val shape: Shape, val outset: Dp) : ModifierNodeElement<FocusRingNode>() {
    override fun create(): FocusRingNode = FocusRingNode(color, shape, outset)

    override fun update(node: FocusRingNode) {
        node.color = color
        node.shape = shape
        node.outset = outset
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "focusRing"
        properties["color"] = color
        properties["shape"] = shape
        properties["outset"] = outset
    }
}

private class FocusRingNode(var color: Color, var shape: Shape, var outset: Dp) : Modifier.Node(), FocusEventModifierNode, DrawModifierNode {
    private var focused = false

    override fun onFocusEvent(focusState: FocusState) {
        // isFocused, not hasFocus: a row whose inner action has the focus must not ring as well.
        if (focusState.isFocused != focused) {
            focused = focusState.isFocused
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!focused) return
        val width = FocusRingWidth.toPx()
        // The stroke is centred on the outline, so the outline runs half a ring width inside the outer edge.
        val grow = outset.toPx() - width / 2
        val ring = Size(size.width + 2 * grow, size.height + 2 * grow)
        translate(-grow, -grow) {
            drawOutline(shape.createOutline(ring, layoutDirection, this), color, style = Stroke(width))
        }
    }
}
