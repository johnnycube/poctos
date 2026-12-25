package io.github.johnnycube.poctos.ui.context

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ContextRailTest {
    private fun badge(name: String) = ClusterBadge(ClusterId("id-$name"), name, RoleAdvice.READ_ONLY, listOf("os:reader"))

    /** At a large font the name takes a second line and the tile grows with it; the normal size keeps its form. */
    @Test
    fun aTileGrowsWithTheFont() {
        fun height(name: String, fontScale: Float): Int {
            var found = 0
            ScreenshotMatrix.render(ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK), fontScale = fontScale, content = {
                ContextRail(ContextBarState(), RailState(listOf(badge(name))), ContextBarActions())
            }) { found = onNodeWithTag(ContextTags.railCluster(name)).fetchSemanticsNode().size.height }
            return found
        }
        assertEquals(56, height("garage-admin", 1f))
        val one = height("lab", 2f)
        val two = height("garage-admin", 2f)
        assertTrue(two > one, "$one with a short name, $two with a long one")
        assertEquals(two, height("a-rather-long-context-name", 2f), "never more than two lines")
    }

    /**
     * A cluster removed above the focused tile, for example on Home's Manage beside the rail: the focus stays on the
     * cluster it was on. Each tile is its cluster's, not a place in the list that the next cluster moves into.
     */
    @Test
    fun theFocusStaysOnItsClusterWhenOneAboveIsRemoved() = runDesktopComposeUiTest(width = 400, height = 800) {
        var clusters by mutableStateOf(listOf("homelab", "garage", "lab", "staging").map(::badge))
        setContent {
            PoctosTheme { ContextRail(ContextBarState(), RailState(clusters), ContextBarActions()) }
        }
        onNodeWithTag(ContextTags.railCluster("lab")).performSemanticsAction(SemanticsActions.RequestFocus)
        onNodeWithTag(ContextTags.railCluster("lab")).assertIsFocused()

        clusters = clusters.filterNot { it.name == "homelab" }
        waitForIdle()

        onNodeWithTag(ContextTags.railCluster("lab")).assertIsFocused()
        onNodeWithTag(ContextTags.railCluster("staging")).assertIsNotFocused()
    }
}
