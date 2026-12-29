package io.github.johnnycube.poctos.ui.testing

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.layout.ListEndRoom
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Where the last row of a list scrolled to its end ends, and where the list does, in the window. */
data class ListEnd(val row: Dp, val list: Dp)

/** Scrolls [list] to its end. It fails for a list that has nothing to scroll, whose end would say nothing. */
@OptIn(ExperimentalTestApi::class)
fun DesktopComposeUiTest.endOf(list: SemanticsMatcher): ListEnd {
    fun left() = onNode(list).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].run { maxValue() - value() }
    assertTrue(left() > 0f, "all rows are in view")
    // Step by step: one scroll past rows of different heights may stop short of the end.
    repeat(MOST_STEPS) {
        if (left() <= 0f) return@repeat
        onNode(list).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, STEP) }
        waitForIdle()
    }
    assertTrue(left() <= 0f, "the end is not reached")
    val node = onNode(list).fetchSemanticsNode()
    return with(node.layoutInfo.density) {
        ListEnd(node.children.maxOf { it.positionInRoot.y + it.size.height }.toDp(), (node.positionInRoot.y + node.size.height).toDp())
    }
}

/**
 * The last row of [list] can be scrolled clear of a tablet's floating taskbar: [ListEndRoom] is below it in an expanded
 * window, in place of the list's own margin [least] and not beside it. A phone held sideways, a medium window and a phone
 * have no such bar and keep [least].
 */
@OptIn(ExperimentalTestApi::class)
fun assertRoomForTheTaskbar(list: SemanticsMatcher, least: Dp, content: @Composable () -> Unit) {
    fun room(size: ScreenshotSize, height: Int = 500): Dp {
        var room = 0.dp
        ScreenshotMatrix.render(ScreenshotVariant(size, ScreenshotTheme.DARK), height, content = { content() }) {
            room = endOf(list).let { it.list - it.row }
        }
        return room
    }
    val expanded = room(ScreenshotSize.EXPANDED)
    assertTrue(expanded >= ListEndRoom, "$expanded below the last row of an expanded window")
    // A row may have a margin of its own, the same in each window.
    val more = ListEndRoom - least
    assertEquals(more, expanded - room(ScreenshotSize.EXPANDED, height = 400), "more than on a phone held sideways")
    assertEquals(more, expanded - room(ScreenshotSize.MEDIUM), "more than in a medium window")
    assertEquals(more, expanded - room(ScreenshotSize.COMPACT), "more than on a phone")
}

private const val STEP = 300f
private const val MOST_STEPS = 200
