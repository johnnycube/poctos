package io.github.johnnycube.poctos.feature.shell

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

    /**
     * One way to add a cluster per place, as in pock8s: on a wide Home, Home's own "Add cluster" and the rail's +. The
     * breadcrumb beside the rail shows a cluster once one is open and offers no third add before that.
     */
    @Test
    fun aWideHomeOffersOneAddPerPlace() {
        ScreenshotMatrix.render(expanded, content = { ShellScreen(ShellSamples.home, {}) }) {
            val adds = onAllNodes(
                hasClickAction() and (hasText("Add", substring = true) or hasContentDescription("Add", substring = true)),
            ).fetchSemanticsNodes()
            onNodeWithTag(HomeTags.ADD).assertExists()
            onNodeWithTag(ContextTags.ADD).assertExists()
            onNodeWithTag(ContextTags.CLUSTER).assertDoesNotExist()
            assertEquals(2, adds.size, "add actions: " + adds.map { it.config })
        }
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

    /**
     * At twice the font size on a 320 dp phone, Remove goes below the cluster's text instead of squeezing it, and the
     * title goes below Add cluster instead of breaking inside the word. At the normal size both stay beside.
     */
    @Test
    fun aLargeFontMovesActionsBelowInsteadOfSqueezingTheText() {
        listOf(1f to false, 2f to true).forEach { (fontScale, below) ->
            ScreenshotMatrix.render(compact, width = 320, fontScale = fontScale, content = { ShellScreen(ShellSamples.home, {}) }) {
                val name = onNodeWithText("basement", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val remove = onNodeWithTag(HomeTags.remove("basement")).fetchSemanticsNode().boundsInRoot
                val title = onNodeWithText("Clusters").fetchSemanticsNode().boundsInRoot
                val add = onNodeWithTag(HomeTags.ADD).fetchSemanticsNode().boundsInRoot
                assertEquals(below, remove.top >= name.bottom, "Remove below the name at font scale $fontScale")
                assertEquals(below, title.top >= add.bottom, "Title below Add cluster at font scale $fontScale")
            }
        }
    }

    /** At twice the font size on a small phone, the sheet scrolls and both of its buttons can be reached. */
    @Test
    fun atTwiceTheFontSizeTheRemovalSheetReachesItsButtons() {
        val intents = mutableListOf<ShellIntent>()
        ScreenshotMatrix.render(compact, height = 640, width = 320, fontScale = 2f, content = { ShellScreen(ShellSamples.removal, intents::add) }) {
            onNodeWithTag(HomeTags.CONFIRM_REMOVAL).performScrollTo().assertIsDisplayed().performClick()
        }
        assertEquals(listOf<ShellIntent>(ShellIntent.ConfirmRemoval), intents)
    }

    @Test
    fun atTwiceTheFontSizeTheEmptyHomeReachesTheImport() {
        ScreenshotMatrix.render(compact, height = 640, width = 320, fontScale = 2f, content = { ShellScreen(ShellSamples.empty, {}) }) {
            onNodeWithTag(HomeTags.IMPORT).performScrollTo().assertIsDisplayed()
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
