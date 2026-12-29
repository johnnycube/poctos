package io.github.johnnycube.poctos.ui.testing

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import kotlin.test.assertTrue

/**
 * [list], whose lines are narrower than a tablet's window, scrolls when one swipes up at the window's right edge, where nothing
 * is drawn. [width] and [height] are the window's, wide enough for such an edge and low enough that there is something to scroll.
 */
@OptIn(ExperimentalTestApi::class)
fun assertScrollsBesideItsText(
    list: SemanticsMatcher,
    height: Int = 400,
    width: Int = ScreenshotSize.EXPANDED.width,
    fontScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK)
    ScreenshotMatrix.render(expanded, height, width, fontScale, content = { content() }) {
        fun range() = onNode(list).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue(range().maxValue() > 0f, "all of it is in view")
        onRoot().performTouchInput { swipe(Offset(right - 20f, bottom - 20f), Offset(right - 20f, top + 20f)) }
        waitForIdle()
        assertTrue(range().value() > 0f, "a swipe beside the text scrolls nothing")
    }
}
