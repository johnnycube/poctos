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
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class ContextRailTest {
    private fun badge(name: String) = ClusterBadge(ClusterId("id-$name"), name, RoleAdvice.READ_ONLY, listOf("os:reader"))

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
