package io.github.johnnycube.poctos.feature.shell

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.ui.context.ContextTags
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.theme.Dimensions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
    private val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.LIGHT)

    @Test
    fun aRowOpensItsClusterAndTheRoleIsSaidInWords() {
        val intents = mutableListOf<ShellIntent>()
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.home, intents::add) }) {
            onNodeWithText("admin: can reset the cluster").assertExists()
            onNodeWithText("read-only (os:reader)").assertExists()
            onNodeWithText("Certificate expired on 2026-11-30").assertExists()
            onNodeWithTag(HomeTags.cluster("homelab")).performClick()
        }
        assertEquals(listOf<ShellIntent>(ShellIntent.OpenCluster(ClusterId("homelab"))), intents)
    }

    @Test
    fun removalAsksBeforeItDeletes() {
        val intents = mutableListOf<ShellIntent>()
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.home, intents::add) }) {
            onNodeWithTag(HomeTags.remove("edge-admin")).performClick()
        }
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.removal, intents::add) }) {
            onNodeWithText("Remove homelab?").assertExists()
            onNodeWithTag(HomeTags.CONFIRM_REMOVAL).performClick()
        }
        assertEquals(listOf(ShellIntent.RequestRemoval(ClusterId("edge")), ShellIntent.ConfirmRemoval), intents)
    }

    /** The row action is drawn smaller than a stand-alone button, but its target is not. */
    @Test
    fun everyActionOfHomeHasATouchTargetOf48Dp() {
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.removal, {}) }) {
            val minimum = with(density) { Dimensions.MinTouchTarget.toPx() }
            listOf(HomeTags.ADD, HomeTags.remove("edge-admin"), HomeTags.remove("homelab"), HomeTags.CONFIRM_REMOVAL).forEach { tag ->
                val target = onNodeWithTag(tag).fetchSemanticsNode().touchBoundsInRoot
                assertTrue(target.width >= minimum && target.height >= minimum, "$tag has a target of ${target.size}")
            }
        }
    }

    @Test
    fun theEmptyHomeLeadsToTheImport() {
        val intents = mutableListOf<ShellIntent>()
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.empty, intents::add) }) {
            onNodeWithTag(HomeTags.IMPORT).performClick()
        }
        assertEquals(listOf<ShellIntent>(ShellIntent.AddCluster), intents)
    }

    @Test
    fun theRailOpensAClusterInOneTapAndTheChipGoesBackToItsMachines() {
        val intents = mutableListOf<ShellIntent>()
        ScreenshotMatrix.render(expanded, content = { ShellScreen(ShellSamples.members, intents::add) }) {
            onNodeWithTag(ContextTags.railCluster("edge-admin")).performClick()
            onNodeWithTag(ContextTags.CLUSTER).performClick()
            onNodeWithTag(ContextTags.HOME).performClick()
        }
        assertEquals(
            listOf(ShellIntent.OpenCluster(ClusterId("edge")), ShellIntent.OpenCluster(ClusterId("homelab")), ShellIntent.GoHome),
            intents,
        )
    }
}
