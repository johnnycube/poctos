package io.github.johnnycube.poctos.ui.empty

import androidx.compose.material3.Text
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.chips.RowAction
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EmptyStateTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)

    /**
     * An empty state that answers what the user did is announced once it shows, politely, as one live region with its
     * heading; any other is not, so a list that empties by itself does not interrupt. The pane passes it through.
     */
    @Test
    fun onlyAnAnnouncedEmptyStateIsALiveRegion() {
        listOf(true, false).forEach { announced ->
            ScreenshotMatrix.render(compact, content = { _ ->
                EmptyPane(PoctosIcons.Node, "Outcome unknown", "Look at the machine before you try again.", announced = announced)
            }) {
                val text = onNodeWithTag(EmptyStateTags.TEXT).fetchSemanticsNode().config
                assertEquals(if (announced) LiveRegionMode.Polite else null, text.getOrNull(SemanticsProperties.LiveRegion))
                assertTrue(text.contains(SemanticsProperties.Heading))
            }
            ScreenshotMatrix.render(compact, content = { _ ->
                EmptyState(PoctosIcons.Node, "Outcome unknown", "Look at the machine before you try again.", announced = announced)
            }) {
                val text = onNodeWithTag(EmptyStateTags.TEXT).fetchSemanticsNode().config
                assertEquals(if (announced) LiveRegionMode.Polite else null, text.getOrNull(SemanticsProperties.LiveRegion))
            }
        }
    }

    /** TalkBack reads the title and the sentence as one heading; the icon says nothing, the action is a stop of its own. */
    @Test
    fun theTitleAndTheSentenceAreOneHeadingAndTheActionItsOwnStop() {
        var cleared = 0
        ScreenshotMatrix.render(compact, content = { _ ->
            EmptyPane(PoctosIcons.Search, "No line matches", "Clear the filter to see every line.") {
                RowAction(onClick = { cleared++ }) { Text("Clear the filter") }
            }
        }) {
            val text = onNodeWithTag(EmptyStateTags.TEXT).fetchSemanticsNode().config
            val texts = text.getOrNull(SemanticsProperties.Text)?.map { it.text }
            assertEquals(listOf("No line matches", "Clear the filter to see every line."), texts)
            assertTrue(text.contains(SemanticsProperties.Heading))
            assertFalse(text.contains(SemanticsProperties.ContentDescription), "the icon is decoration")
            onNode(hasText("Clear the filter") and hasClickAction()).performClick()
            assertEquals(1, cleared)
        }
    }

    /** Centred in its pane, never wider than the sentence reads well, and whole at twice the font size on a phone. */
    @Test
    fun itIsCentredNarrowAndScrollsWhenItDoesNotFit() {
        val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.LIGHT)
        ScreenshotMatrix.render(expanded, content = { _ -> EmptyPane(PoctosIcons.Node, "No machine open", "Choose a machine.") }) {
            val root = onRoot().getUnclippedBoundsInRoot()
            val text = onNodeWithTag(EmptyStateTags.TEXT).getUnclippedBoundsInRoot()
            assertTrue(text.right - text.left <= EmptyStateMaxWidth, "at most $EmptyStateMaxWidth wide")
            assertEquals((root.left + root.right) / 2, (text.left + text.right) / 2, absoluteDp = 1f)
            assertEquals((root.top + root.bottom) / 2, (text.top + text.bottom) / 2, absoluteDp = 40f)
        }
        ScreenshotMatrix.render(compact, width = 320, height = 300, fontScale = 2f, content = { _ ->
            EmptyPane(PoctosIcons.Node, "No machine to open", "The list of machines could not be read. Once it loads, choose one.")
        }) {
            // Taller than the window, so it starts at the top and scrolls rather than being cut above and below.
            assertTrue(onNodeWithTag(EmptyStateTags.TEXT).getUnclippedBoundsInRoot().top >= 0.dp)
        }
    }

    private fun assertEquals(expected: Dp, actual: Dp, absoluteDp: Float) =
        assertTrue((expected - actual).value in -absoluteDp..absoluteDp, "$actual is not within $absoluteDp of $expected")
}
