package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.feature.shell.home.HomeScreen
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.feature.shell.home.RemoveFocus
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.context.ContextTags
import io.github.johnnycube.poctos.ui.context.RailState
import io.github.johnnycube.poctos.ui.layout.LocalShortWindow
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.assertWholeContaining
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class HomeUiTest {
    private companion object {
        const val MAX_TABS = 24
        const val ELSEWHERE = "elsewhere"

        /** How long the announcement holds its text: long enough to be read out, then it leaves no stop behind. */
        const val ANNOUNCED_FOR_MILLIS = 1_000L
    }

    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
    private val medium = ScreenshotVariant(ScreenshotSize.MEDIUM, ScreenshotTheme.DARK)
    private val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.LIGHT)

    /** Before its notices are known a row says nothing of its certificate, not "valid until" a date already past. */
    @Test
    fun aCertificateLineWaitsForItsNotices() = runDesktopComposeUiTest(width = 400, height = 860) {
        var rows by mutableStateOf(ShellSamples.rows.map { it.copy(certificateNotices = null) })
        setContent { PoctosTheme { HomeScreen(rows, ready = true, onIntent = {}) } }
        onNodeWithText("Certificate valid until", substring = true).assertDoesNotExist()
        onNodeWithText("Certificate expired on", substring = true).assertDoesNotExist()
        onNodeWithText("garage-admin").assertExists()

        rows = ShellSamples.rows
        waitForIdle()
        onNodeWithText("Certificate expired on 2026-11-30").assertExists()
        onNodeWithText("Certificate valid until 2027-12-01").assertExists()
    }

    @Test
    fun settingsAndAboutAreAtTheFootOfHomeWithClustersAndWithout() {
        for (state in listOf(ShellSamples.home, ShellSamples.empty)) {
            val intents = mutableListOf<ShellIntent>()
            ScreenshotMatrix.render(compact, content = { ShellScreen(state, intents::add) }) {
                for (tag in listOf(HomeTags.SETTINGS, HomeTags.ABOUT)) {
                    // Under the button of an empty Home they do not scroll, they are there.
                    if (state.clusters.isNotEmpty()) onNodeWithTag(tag).performScrollTo()
                    onNodeWithTag(tag).assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
                }
                assertEquals(listOf(ShellIntent.OpenSettings, ShellIntent.OpenAbout), intents.toList())
            }
        }
    }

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

    /** As in pock8s, a row has no Remove of its own: removing is behind Manage, so a tap on a row never lands on it. */
    @Test
    fun homeShowsRemoveOnlyWhileManaging() {
        val intents = mutableListOf<ShellIntent>()
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.home, intents::add) }) {
            ShellSamples.rows.forEach { onNodeWithTag(HomeTags.remove(it.badge.name)).assertDoesNotExist() }
            onNodeWithTag(HomeTags.MANAGE).assertTextContains("Manage").performClick()
        }
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.managing, intents::add) }) {
            ShellSamples.rows.forEach { row ->
                onNodeWithTag(HomeTags.remove(row.badge.name)).assertExists()
                val line = onNodeWithTag(HomeTags.cluster(row.badge.name)).fetchSemanticsNode()
                assertNull(line.config.getOrNull(SemanticsActions.OnClick), "${row.badge.name} opens nothing while managing")
            }
            onNodeWithTag(HomeTags.MANAGE).assertTextContains("Done").performClick()
        }
        assertEquals(listOf<ShellIntent>(ShellIntent.StartManaging, ShellIntent.StopManaging), intents)
    }

    /**
     * While managing, the action carries the mode as its state description; it is no live region itself, which would
     * speak twice on the tap that changes it. Each Remove says which cluster it removes.
     */
    @Test
    fun theModeAndEachRemoveAreSaidToAScreenReader() {
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.home, {}) }) {
            val manage = onNodeWithTag(HomeTags.MANAGE).fetchSemanticsNode().config
            assertNull(manage.getOrNull(SemanticsProperties.LiveRegion))
            assertNull(manage.getOrNull(SemanticsProperties.StateDescription))
        }
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.managing, {}) }) {
            val done = onNodeWithTag(HomeTags.MANAGE).fetchSemanticsNode().config
            assertNull(done.getOrNull(SemanticsProperties.LiveRegion))
            assertEquals("Managing: every cluster shows Remove", done.getOrNull(SemanticsProperties.StateDescription))
            onNodeWithTag(HomeTags.remove("garage-admin")).assert(hasContentDescription("Remove garage-admin"))
        }
    }

    /**
     * A switch that Manage or Done did not make (Back, Esc, the last removal) is announced by one polite live region
     * outside the list, so it speaks even when the title has scrolled away. It says nothing on first show or after a
     * recreation, and it empties again after a second: a description that stayed would be a silent stop for a screen
     * reader's swipe, read before everything else.
     */
    @Test
    fun aSwitchFromElsewhereIsAnnouncedOnceFromOutsideTheList() = runDesktopComposeUiTest(width = 400, height = 220) {
        var managing by mutableStateOf(false)
        val recreation = RecreationTester(this)
        recreation.setContent { PoctosTheme { HomeScreen(ShellSamples.rows, ready = true, onIntent = {}, managing = managing) } }
        assertNull(announcement(), "nothing is said on first show")
        onNode(hasScrollAction()).performScrollToNode(hasTestTag(HomeTags.cluster("homelab")))
        onNodeWithTag(HomeTags.MANAGE).assertDoesNotExist()
        mainClock.autoAdvance = false
        listOf(true to "Managing: every cluster shows Remove", false to "Managing ended").forEach { (on, said) ->
            managing = on
            mainClock.advanceTimeBy(ANNOUNCED_FOR_MILLIS / 2)
            assertEquals(said, announcement())
            mainClock.advanceTimeBy(ANNOUNCED_FOR_MILLIS)
            assertNull(announcement(), "'$said' is gone after it was said")
        }
        mainClock.autoAdvance = true
        managing = true
        recreation.recreate()
        assertNull(announcement(), "nothing is said again after a recreation")
    }

    /**
     * A tap on Manage or Done is not announced: the action has the focus and says the new state itself (its label and
     * state description), so the live region would say it a second time.
     */
    @Test
    fun theActionsOwnSwitchIsNotAnnouncedTwice() = runDesktopComposeUiTest(width = 400, height = 860) {
        var managing by mutableStateOf(false)
        setContent {
            PoctosTheme {
                HomeScreen(ShellSamples.rows, ready = true, managing = managing, onIntent = { intent ->
                    if (intent == ShellIntent.StartManaging) managing = true
                    if (intent == ShellIntent.StopManaging) managing = false
                })
            }
        }
        mainClock.autoAdvance = false
        repeat(2) {
            onNodeWithTag(HomeTags.MANAGE).performClick()
            mainClock.advanceTimeBy(ANNOUNCED_FOR_MILLIS / 2)
            assertNull(announcement(), "a tap on the action itself is not announced (managing=$managing)")
        }
        mainClock.autoAdvance = true
        assertFalse(managing)
    }

    /**
     * The shell's removal as the view model does it: Remove opens the question, its answer closes it at once, and the
     * cluster goes when the store has removed it ([finishRemoval]).
     */
    private class RemovingShell {
        var state by mutableStateOf(ShellSamples.managing)
        private var confirmed: ClusterRow? = null

        fun onIntent(intent: ShellIntent) {
            when (intent) {
                is ShellIntent.RequestRemoval -> state = state.copy(confirmRemoval = state.clusters.first { it.badge.id == intent.id })
                ShellIntent.CancelRemoval -> state = state.copy(confirmRemoval = null)
                ShellIntent.ConfirmRemoval -> {
                    confirmed = state.confirmRemoval
                    state = state.copy(confirmRemoval = null)
                }
                else -> Unit
            }
        }

        fun finishRemoval() {
            val rows = state.clusters - checkNotNull(confirmed)
            state = state.copy(clusters = rows, rail = RailState(rows.map { it.badge }))
            confirmed = null
        }
    }

    private fun ComposeUiTest.announcement(): String? {
        val node = onNodeWithTag(HomeTags.ANNOUNCEMENT, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, node.config.getOrNull(SemanticsProperties.LiveRegion))
        return node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
    }

    private fun ComposeUiTest.tabTo(tag: String) {
        repeat(MAX_TABS) {
            if (onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true) return
            onRoot().performKeyInput { pressKey(Key.Tab) }
        }
        onNodeWithTag(tag).assertIsFocused()
    }

    /**
     * With a keyboard, the focus does not fall out of the screen when the Remove that held it goes away: when the mode
     * ends (Esc, Back) or its cluster is removed, the focus goes to Manage; when the last cluster is removed, to the
     * import.
     */
    @Test
    fun theFocusGoesToManageWhenItsRemoveGoesAway() = runDesktopComposeUiTest(width = 400, height = 860) {
        var managing by mutableStateOf(true)
        var rows by mutableStateOf(ShellSamples.rows)
        setContent { PoctosTheme { HomeScreen(rows, ready = true, onIntent = {}, managing = managing) } }
        tabTo(HomeTags.remove("garage-admin"))
        runOnIdle { rows = rows.filterNot { it.badge.name == "garage-admin" } }
        onNodeWithTag(HomeTags.MANAGE).assertIsFocused()

        tabTo(HomeTags.remove("homelab"))
        runOnIdle { managing = false }
        onNodeWithTag(HomeTags.MANAGE).assertIsFocused()

        runOnIdle {
            managing = true
            rows = rows.take(1)
        }
        tabTo(HomeTags.remove("basement"))
        runOnIdle { rows = emptyList() }
        onNodeWithTag(HomeTags.IMPORT).assertIsFocused()
    }

    /** In a short window the empty Home has no button of its own, so the focus goes to what it has, its About. */
    @Test
    fun theFocusGoesToAboutWhenTheLastRemoveGoesAwayInAShortWindow() = runDesktopComposeUiTest(width = 780, height = 300) {
        var rows by mutableStateOf(ShellSamples.rows.take(1))
        setContent {
            CompositionLocalProvider(LocalShortWindow provides true) {
                PoctosTheme { HomeScreen(rows, ready = true, onIntent = {}, managing = true) }
            }
        }
        tabTo(HomeTags.remove("basement"))
        runOnIdle { rows = emptyList() }
        onNodeWithTag(HomeTags.IMPORT).assertDoesNotExist()
        onNodeWithTag(HomeTags.ABOUT).assertIsFocused()
    }

    /**
     * Removing goes through the question: the focus moves from Remove into it, and when the question has removed the
     * cluster, the focus goes to Manage.
     */
    @Test
    fun theFocusGoesToManageAfterARemovalThroughTheQuestion() {
        val shell = RemovingShell()
        ScreenshotMatrix.render(compact, content = { ShellScreen(shell.state, shell::onIntent) }) {
            tabTo(HomeTags.remove("garage-admin"))
            onRoot().performKeyInput { pressKey(Key.Enter) }
            tabTo(HomeTags.CONFIRM_REMOVAL)
            onRoot().performKeyInput { pressKey(Key.Enter) }
            runOnIdle { shell.finishRemoval() }
            onNodeWithTag(HomeTags.remove("garage-admin")).assertDoesNotExist()
            onNodeWithTag(HomeTags.MANAGE).assertIsFocused()
        }
    }

    /** When the focus is elsewhere, on the rail here, the end of the mode leaves it there. */
    @Test
    fun theFocusStaysWhereItIsWhenNoRemoveHadIt() {
        var state by mutableStateOf(ShellSamples.managing)
        ScreenshotMatrix.render(expanded, content = { ShellScreen(state, {}) }) {
            tabTo(HomeTags.remove("homelab"))
            tabTo(ContextTags.railCluster("garage-admin"))
            runOnIdle { state = state.copy(managing = false) }
            onNodeWithTag(ContextTags.railCluster("garage-admin")).assertIsFocused()
            onNodeWithTag(HomeTags.MANAGE).assertIsNotFocused()
        }
    }

    /** A question that was cancelled is forgotten: when its cluster goes later, the focus stays where it is, on the rail. */
    @Test
    fun aCancelledQuestionDoesNotPullTheFocusLater() {
        val shell = RemovingShell()
        ScreenshotMatrix.render(expanded, content = { ShellScreen(shell.state, shell::onIntent) }) {
            tabTo(HomeTags.remove("garage-admin"))
            onRoot().performKeyInput { pressKey(Key.Enter) }
            tabTo(HomeTags.CONFIRM_REMOVAL)
            onNodeWithText("Cancel").performSemanticsAction(SemanticsActions.OnClick)
            tabTo(ContextTags.railCluster("basement"))
            runOnIdle { shell.state = shell.state.copy(clusters = shell.state.clusters.filter { it.badge.name != "garage-admin" }) }
            onNodeWithTag(HomeTags.remove("garage-admin")).assertDoesNotExist()
            onNodeWithTag(ContextTags.railCluster("basement")).assertIsFocused()
        }
    }

    /** A question opened and answered with the mouse while a keyboard is in use: the focus went into it, and then to Manage. */
    @Test
    fun aQuestionTakesTheFocusAlsoFromTheRail() {
        val shell = RemovingShell()
        ScreenshotMatrix.render(expanded, content = { ShellScreen(shell.state, shell::onIntent) }) {
            tabTo(ContextTags.railCluster("basement"))
            onNodeWithTag(HomeTags.remove("garage-admin")).performSemanticsAction(SemanticsActions.OnClick)
            // Under a question the rail is out of a screen reader's reach.
            onNodeWithTag(ContextTags.railCluster("basement"), useUnmergedTree = true).assertIsNotFocused()
            onNodeWithTag(HomeTags.CONFIRM_REMOVAL).performSemanticsAction(SemanticsActions.OnClick)
            runOnIdle { shell.finishRemoval() }
            onNodeWithTag(HomeTags.MANAGE).assertIsFocused()
        }
    }

    /** A Remove that had the focus when Home left is forgotten: back on Home, the end of the mode leaves the focus alone. */
    @Test
    fun aRemoveFocusedWhenHomeLeftIsForgotten() = runDesktopComposeUiTest(width = 400, height = 860) {
        var managing by mutableStateOf(true)
        var shown by mutableStateOf(true)
        val removeFocus = RemoveFocus()
        setContent {
            PoctosTheme {
                Column {
                    Box(Modifier.size(48.dp).testTag(ELSEWHERE).focusable())
                    if (shown) HomeScreen(ShellSamples.rows, ready = true, onIntent = {}, managing = managing, removeFocus = removeFocus)
                }
            }
        }
        tabTo(HomeTags.remove("homelab"))
        runOnIdle {
            shown = false
            managing = false
        }
        runOnIdle {
            shown = true
            managing = true
        }
        tabTo(ELSEWHERE)
        runOnIdle { managing = false }
        onNodeWithTag(ELSEWHERE).assertIsFocused()
    }

    /** The focus is only asked of a control that is there: rows that go while Home is not ready leave no import button. */
    @Test
    fun theFocusIsNotAskedOfAnImportThatIsNotThere() = runDesktopComposeUiTest(width = 400, height = 860) {
        var rows by mutableStateOf(ShellSamples.rows)
        setContent { PoctosTheme { HomeScreen(rows, ready = false, onIntent = {}, managing = true) } }
        tabTo(HomeTags.remove("homelab"))
        runOnIdle { rows = emptyList() }
        waitForIdle()
        onNodeWithTag(HomeTags.IMPORT).assertDoesNotExist()
    }

    /** Esc goes back, and the shell's Back leaves Manage before anything else (ShellViewModelTest). */
    @Test
    fun escapeAsksTheShellToGoBackWhileManaging() {
        val intents = mutableListOf<ShellIntent>()
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.managing, intents::add) }) {
            onNodeWithTag(ShellTags.ROOT).performKeyInput { pressKey(Key.Escape) }
        }
        assertEquals(listOf<ShellIntent>(ShellIntent.Back), intents)
    }

    /**
     * The mode is the shell's saved state; the list's scroll position is Home's own. Switching the mode keeps the
     * position, and so does a recreation (rotation) in the middle of it.
     */
    @Test
    fun manageKeepsTheScrollPositionAcrossTheSwitchAndARecreation() = runDesktopComposeUiTest(width = 400, height = 220) {
        var managing by mutableStateOf(false)
        val recreation = RecreationTester(this)
        recreation.setContent { PoctosTheme { HomeScreen(ShellSamples.rows, ready = true, onIntent = {}, managing = managing) } }
        onNode(hasScrollAction()).performScrollToNode(hasTestTag(HomeTags.cluster("homelab")))
        val top = onNodeWithTag(HomeTags.cluster("homelab")).fetchSemanticsNode().boundsInRoot.top
        runOnIdle { managing = true }
        recreation.recreate()
        onNodeWithTag(HomeTags.remove("homelab")).assertIsDisplayed()
        val after = onNodeWithTag(HomeTags.cluster("homelab")).fetchSemanticsNode().boundsInRoot.top
        assertTrue(abs(after - top) < 1f, "homelab moved from $top to $after")
        onNodeWithText("Clusters").assertDoesNotExist()
    }

    /** The question is drawn over the whole window, to its edge: its answers stay above the navigation bar and beside the camera. */
    @Test
    fun theRemovalQuestionsAnswersAreClearOfTheBarAndTheCamera() = ScreenshotMatrix.render(
        compact,
        content = { FakeInsets(cutoutLeft = 40, bar = 48) { ShellScreen(ShellSamples.removal, {}) } },
    ) {
        val cancel = onNodeWithText("Cancel").fetchSemanticsNode().boundsInRoot
        val remove = onNodeWithTag(HomeTags.CONFIRM_REMOVAL).fetchSemanticsNode().boundsInRoot
        assertTrue(maxOf(cancel.bottom, remove.bottom) <= compact.size.height - 48, "$cancel, $remove")
        assertTrue(cancel.left >= 40, "$cancel")
    }

    @Test
    fun removalAsksBeforeItDeletes() {
        val intents = mutableListOf<ShellIntent>()
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.managing, intents::add) }) {
            onNodeWithTag(HomeTags.remove("garage-admin")).performClick()
        }
        ScreenshotMatrix.render(compact, content = { ShellScreen(ShellSamples.removal, intents::add) }) {
            onNodeWithText("Remove homelab?").assertExists()
            // A finger presses it only once it stood there for a moment.
            mainClock.advanceTimeBy(400)
            onNodeWithTag(HomeTags.CONFIRM_REMOVAL).performClick()
        }
        assertEquals(listOf(ShellIntent.RequestRemoval(ClusterId("garage")), ShellIntent.ConfirmRemoval), intents)
    }

    /**
     * One way to add a cluster on one screen, in the same words: the dock's or the rail's, or the button of a Home without
     * clusters. None while the import is open, and none in the dock while a cluster is in its place.
     */
    @Test
    fun oneScreenOffersOneWayToAddACluster() {
        val importing = ShellSamples.home.copy(stack = DrillStack(Route.Home).push(Route.AddCluster))
        val about = ShellSamples.empty.copy(stack = DrillStack(Route.Home).push(Route.About))
        for (size in ScreenshotSize.entries) {
            val rail = size == ScreenshotSize.EXPANDED
            val cases = listOf(
                ShellSamples.home to ContextTags.ADD,
                ShellSamples.managing to ContextTags.ADD,
                about to ContextTags.ADD,
                ShellSamples.empty to HomeTags.IMPORT,
                importing to null,
                ShellSamples.members to ContextTags.ADD.takeIf { rail },
            )
            cases.forEach { (state, tag) ->
                val what = "$size, ${state.stack.top}, ${state.clusters.size} clusters"
                ScreenshotMatrix.render(ScreenshotVariant(size, ScreenshotTheme.LIGHT), content = { ShellScreen(state, {}) }) {
                    val adds = onAllNodes(
                        hasClickAction() and (hasText("Add", substring = true) or hasContentDescription("Add", substring = true)),
                    ).fetchSemanticsNodes()
                    assertEquals(listOfNotNull(tag), adds.map { it.config[SemanticsProperties.TestTag] }, what)
                    adds.forEach {
                        val said = it.config.getOrNull(SemanticsProperties.ContentDescription)?.single()
                            ?: it.config[SemanticsProperties.Text].single().text
                        assertEquals("Add cluster", said, what)
                    }
                }
            }
        }
    }

    /** At twice the font size on a 320 dp phone too, the dock's Add cluster is whole and keeps its target. */
    @Test
    fun theDockAddsAClusterAtEveryFontSize() {
        val intents = mutableListOf<ShellIntent>()
        listOf(1f, 2f).forEach { fontScale ->
            ScreenshotMatrix.render(compact, width = 320, fontScale = fontScale, content = {
                ShellScreen(ShellSamples.home, intents::add)
            }) {
                val minimum = with(density) { Dimensions.MinTouchTarget.toPx() }
                val add = onNodeWithTag(ContextTags.ADD).assertIsDisplayed().fetchSemanticsNode()
                assertTrue(
                    add.touchBoundsInRoot.height >= minimum && add.boundsInRoot.right <= 320 * density.density,
                    "${add.boundsInRoot}",
                )
                onNodeWithTag(ContextTags.ADD).performClick()
            }
        }
        assertEquals(listOf<ShellIntent>(ShellIntent.AddCluster, ShellIntent.AddCluster), intents)
    }

    /**
     * Manage stays in the title at every width and in both modes, also at twice the font size on a 320 dp phone: whole
     * inside the window, above the first cluster, and in one place, so a second tap lands where the first did.
     */
    @Test
    fun manageFitsInTheTitleAtEveryWidth() {
        val cases = ScreenshotSize.entries.map { Triple(ScreenshotVariant(it, ScreenshotTheme.LIGHT), it.width, 1f) } +
            Triple(compact, 320, 2f)
        cases.forEach { (variant, width, fontScale) ->
            val what = "${variant.size} at $width dp, font x$fontScale"
            val places = listOf(ShellSamples.home, ShellSamples.managing).map { sample ->
                var place: Rect? = null
                ScreenshotMatrix.render(variant, width = width, fontScale = fontScale, content = { ShellScreen(sample, {}) }) {
                    val pane = onNodeWithTag(ShellTags.PRIMARY_PANE).fetchSemanticsNode().boundsInRoot
                    val manage = onNodeWithTag(HomeTags.MANAGE).fetchSemanticsNode().boundsInRoot
                    val firstRow = onNodeWithTag(HomeTags.cluster("basement")).fetchSemanticsNode().boundsInRoot
                    assertTrue(manage.left >= pane.left && manage.right <= pane.right, "Manage inside the pane: $what")
                    assertTrue(manage.bottom <= firstRow.top, "Manage above the first cluster: $what")
                    place = manage
                }
                checkNotNull(place)
            }
            assertEquals(places[0], places[1], "Manage and Done in both modes: $what")
        }
    }

    /** The row action is drawn smaller than a stand-alone button, but its target is not. */
    @Test
    fun everyActionOfHomeHasATouchTargetOf48Dp() {
        val home = listOf(ContextTags.ADD, HomeTags.MANAGE, HomeTags.remove("garage-admin"), HomeTags.remove("homelab"))
        for ((state, tags) in listOf(ShellSamples.managing to home, ShellSamples.removal to listOf(HomeTags.CONFIRM_REMOVAL))) {
            ScreenshotMatrix.render(compact, content = { ShellScreen(state, {}) }) {
                val minimum = with(density) { Dimensions.MinTouchTarget.toPx() }
                tags.forEach { tag ->
                    val target = onNodeWithTag(tag).fetchSemanticsNode().touchBoundsInRoot
                    assertTrue(target.width >= minimum && target.height >= minimum, "$tag has a target of ${target.size}")
                }
            }
        }
    }

    /**
     * At twice the font size on a 320 dp phone, Remove goes below the cluster's text instead of squeezing it, and the
     * title goes below Manage instead of breaking inside the word. At the normal size both stay beside.
     */
    @Test
    fun aLargeFontMovesActionsBelowInsteadOfSqueezingTheText() {
        listOf(1f to false, 2f to true).forEach { (fontScale, below) ->
            ScreenshotMatrix.render(compact, width = 320, fontScale = fontScale, content = { ShellScreen(ShellSamples.managing, {}) }) {
                val name = onNodeWithText("basement", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val remove = onNodeWithTag(HomeTags.remove("basement")).fetchSemanticsNode().boundsInRoot
                val title = onNodeWithText("Clusters").fetchSemanticsNode().boundsInRoot
                val manage = onNodeWithTag(HomeTags.MANAGE).fetchSemanticsNode().boundsInRoot
                // Below starts at the text's start; beside, it starts after the text. Its height says nothing: a row with a
                // certificate notice is tall enough that Remove, centred beside it, starts below the name's line.
                assertEquals(below, remove.left < name.right, "Remove below the name at font scale $fontScale")
                assertEquals(below, title.top >= manage.bottom, "Title below Manage at font scale $fontScale")
            }
        }
    }

    /**
     * Home shows an endpoint written as a URL with the port it is dialled at, and that port must not
     * be cut, on a phone at twice the font size and beside the name on a wide screen, the last endpoint or not.
     */
    @Test
    fun everyEndpointIsShownWholeWithItsPort() {
        val state = ShellSamples.home.copy(clusters = listOf(ShellSamples.behindProxy))
        listOf(
            Triple(compact, 320, 2f),
            Triple(compact, 360, 1f),
            Triple(expanded, ScreenshotSize.EXPANDED.width, 1f),
        ).forEach { (variant, width, fontScale) ->
            ScreenshotMatrix.render(variant, width = width, fontScale = fontScale, content = { ShellScreen(state, {}) }) {
                assertWholeContaining("talos-api.example.invalid:443", "talos-vip.example.invalid:443", "10.20.0.11")
            }
        }
    }

    /** At twice the font size on a small phone, the sheet scrolls and both of its buttons can be reached. */
    @Test
    fun atTwiceTheFontSizeTheRemovalSheetReachesItsButtons() {
        val intents = mutableListOf<ShellIntent>()
        ScreenshotMatrix.render(compact, height = 640, width = 320, fontScale = 2f, content = {
            ShellScreen(ShellSamples.removal, intents::add)
        }) {
            onNodeWithTag(HomeTags.CONFIRM_REMOVAL).performScrollTo().assertIsDisplayed()
            // A finger presses it only once it stood there for a moment.
            mainClock.advanceTimeBy(400)
            onNodeWithTag(HomeTags.CONFIRM_REMOVAL).performClick()
        }
        assertEquals(listOf<ShellIntent>(ShellIntent.ConfirmRemoval), intents)
    }

    /**
     * A Home without clusters opens with its one way to add one in view, whole and above the dock, at a large font size and
     * on a phone held sideways too, also under the word that the list was lost. In a short window that is the rail or the
     * dock, else Home's own button.
     */
    @Test
    fun anEmptyHomeOpensWithAWayToAddAClusterInView() {
        val windows = listOf(
            Triple(compact, 320 to 640, 2f) to HomeTags.IMPORT,
            Triple(compact, 320 to 560, 2f) to ContextTags.ADD,
            Triple(medium, 780 to 360, 1f) to HomeTags.IMPORT,
            Triple(medium, 780 to 360, 1.5f) to ContextTags.ADD,
            Triple(medium, 780 to 360, 2f) to ContextTags.ADD,
            Triple(expanded, 923 to 411, 2f) to ContextTags.ADD,
            Triple(expanded, 1280 to 800, 2f) to HomeTags.IMPORT,
        )
        val addCluster = hasText("Add cluster") or hasContentDescription("Add cluster")
        val wrong = mutableListOf<String>()
        windows.forEach { (window, tag) ->
            val (variant, size, fontScale) = window
            val (width, height) = size
            listOf(ShellSamples.empty, ShellSamples.empty.copy(listLost = true)).forEach { state ->
                val what = "$width x $height, font x$fontScale, list lost: ${state.listLost}"
                ScreenshotMatrix.render(variant, height, width, fontScale, windowed = true, content = { ShellScreen(state, {}) }) {
                    val adds = onAllNodes(hasClickAction() and addCluster).fetchSemanticsNodes()
                    val node = adds.singleOrNull()
                    if (node == null) {
                        wrong += "$what: ${adds.size} ways to add"
                        return@render
                    }
                    if (node.config[SemanticsProperties.TestTag] != tag) wrong += "$what: ${node.config[SemanticsProperties.TestTag]}"
                    // What is drawn is what there is: nothing of it is cut off by the window, a scroll or the dock.
                    val whole = node.size.width.toFloat() to node.size.height.toFloat()
                    val drawn = node.boundsInRoot.width to node.boundsInRoot.height
                    if (whole != drawn) wrong += "$what: $drawn of $whole in view"
                }
            }
        }
        assertEquals(emptyList(), wrong)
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
            onNodeWithTag(ContextTags.railCluster("garage-admin")).performClick()
            onNodeWithTag(ContextTags.CLUSTER).performClick()
            onNodeWithTag(ContextTags.HOME).performClick()
        }
        assertEquals(
            listOf(ShellIntent.OpenCluster(ClusterId("garage")), ShellIntent.OpenCluster(ClusterId("homelab")), ShellIntent.GoHome),
            intents,
        )
    }
}
