package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.context.ContextTags
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalShortWindow
import io.github.johnnycube.poctos.ui.layout.ProvideLayoutClass
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The member list and the machine beside it, as the shell lays them out. The routes are stand-ins with one control
 * each: the shell cannot show the feature screens in its own tests.
 */
class PanesUiTest {
    private val members = ShellSamples.members.stack.top as Route.Members
    private val machine = Route.Machine(members.cluster, "10.20.0.22", "talos-worker-2", controlPlane = false)
    private val withMachine = ShellSamples.members.copy(stack = ShellSamples.members.stack.push(machine))

    private val routeContent: @Composable (Route) -> Unit = { route ->
        val tag = if (route is Route.Machine) MACHINE else LIST
        TextButton(onClick = {}, modifier = Modifier.testTag(tag)) { Text(tag) }
    }

    /** Tab leaves the list for the machine beside it: the panes are read and walked left to right. */
    @Test
    fun tabGoesFromTheListToTheMachineBesideIt() = runDesktopComposeUiTest(width = 1280, height = 800) {
        setContent {
            PoctosTheme {
                ProvideLayoutClass(LayoutClass.EXPANDED) { ShellScreen(withMachine, onIntent = {}, routeContent = routeContent) }
            }
        }
        onNodeWithTag(LIST).performSemanticsAction(SemanticsActions.RequestFocus)
        onRoot().performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag(MACHINE).assertIsFocused()
    }

    /**
     * A resize changes only how the shell lays out the same drill stack: compact shows the machine's route alone, a wider
     * window the list with it beside again. The stack itself surviving recreation is ShellViewModelTest's.
     */
    @Test
    fun aResizeLaysOutTheSameMachineRoute() = runDesktopComposeUiTest(width = 1280, height = 800) {
        var layout by mutableStateOf(LayoutClass.EXPANDED)
        setContent { PoctosTheme { ProvideLayoutClass(layout) { ShellScreen(withMachine, onIntent = {}, routeContent = routeContent) } } }
        onNodeWithTag(ShellTags.SECONDARY_PANE).assertExists()
        runOnIdle { layout = LayoutClass.COMPACT }
        onNodeWithTag(MACHINE).assertExists()
        onNodeWithTag(LIST).assertDoesNotExist()
        runOnIdle { layout = LayoutClass.MEDIUM }
        onNodeWithTag(LIST).assertExists()
        onNodeWithTag(MACHINE).assertExists()
    }

    /**
     * A member list with no machine open: medium and expanded windows draw the composition root's placeholder
     * beside it: on medium at the list's share beside a machine, so opening one moves nothing, and on expanded at pock8s's
     * 1.4 to 1, wide enough for the table on a tablet. A phone shows the list alone.
     */
    @Test
    fun aListWithNoMachineOpenHasThePlaceholderBesideIt() = runDesktopComposeUiTest(width = 1280, height = 800) {
        var layout by mutableStateOf(LayoutClass.EXPANDED)
        val placeholderFor = mutableListOf<Route>()
        setContent {
            PoctosTheme {
                ProvideLayoutClass(layout) {
                    ShellScreen(
                        ShellSamples.members,
                        onIntent = {},
                        routeContent = routeContent,
                        emptyDetail = { route ->
                            placeholderFor += route
                            Text(PLACEHOLDER, Modifier.testTag(PLACEHOLDER))
                        },
                    )
                }
            }
        }
        onNodeWithTag(LIST).assertExists()
        onNodeWithTag(PLACEHOLDER).assertExists()
        assertEquals(members, placeholderFor.last())
        assertShare(PaneShares.EXPANDED_BESIDE_EMPTY)
        runOnIdle { layout = LayoutClass.COMPACT }
        onNodeWithTag(PLACEHOLDER).assertDoesNotExist()
        onNodeWithTag(ShellTags.SECONDARY_PANE).assertDoesNotExist()
        runOnIdle { layout = LayoutClass.MEDIUM }
        onNodeWithTag(PLACEHOLDER).assertExists()
        assertShare(PaneShares.MEDIUM)
    }

    /** With the dock nothing stands above the pane, with the rail the breadcrumb does: the camera covers neither. */
    @Test
    fun thePanesBeginBelowTheCameraInEveryLayout() = runDesktopComposeUiTest(width = 1280, height = 800) {
        var layout by mutableStateOf(LayoutClass.COMPACT)
        setContent {
            PoctosTheme {
                FakeInsets(cutoutTop = 90) {
                    ProvideLayoutClass(layout) { ShellScreen(ShellSamples.members, onIntent = {}, routeContent = routeContent) }
                }
            }
        }
        for (next in LayoutClass.entries) {
            layout = next
            waitForIdle()
            val top = onNodeWithTag(LIST).fetchSemanticsNode().boundsInRoot.top
            assertTrue(top >= 90, "$next: $top")
        }
    }

    /**
     * The bar at the bottom of the window, a taskbar for one, covers neither pane: with the dock the dock keeps clear of it,
     * with the rail the panes do. The panes end higher by the bar and by no more, so it is not counted twice, also below the
     * band of the demo cluster.
     */
    @Test
    fun thePanesEndAboveTheBarInEveryLayout() {
        for (state in listOf(withMachine, ShellSamples.demoMachine)) {
            for (short in listOf(false, true)) {
                for (layout in LayoutClass.entries) thePanesEndAboveTheBar(state, layout, short)
            }
        }
    }

    private fun thePanesEndAboveTheBar(state: ShellState, layout: LayoutClass, short: Boolean) =
        runDesktopComposeUiTest(width = 1280, height = if (short) 400 else 800) {
            var bar by mutableStateOf(0)
            var keyboard by mutableStateOf(0)
            setContent {
                PoctosTheme {
                    FakeInsets(bar = bar, keyboard = keyboard) {
                        CompositionLocalProvider(LocalShortWindow provides short) {
                            ProvideLayoutClass(layout) { ShellScreen(state, onIntent = {}, routeContent = routeContent) }
                        }
                    }
                }
            }
            fun bottoms(): List<Float> {
                waitForIdle()
                return listOf(ShellTags.PRIMARY_PANE, ShellTags.SECONDARY_PANE)
                    .flatMap { onAllNodesWithTag(it).fetchSemanticsNodes() }
                    .map { it.boundsInRoot.bottom }
            }
            val demo = state.bar.cluster?.demo == true
            val where = "$layout, short: $short, demo: $demo"
            onAllNodesWithTag(ShellTags.DEMO_BAND).assertCountEquals(if (demo && !short) 1 else 0)
            val without = bottoms()
            assertEquals(if (short || layout == LayoutClass.COMPACT) 1 else 2, without.size, where)
            bar = BAR
            assertEquals(without.map { it - BAR }, bottoms(), where)
            // The keyboard does not move their lower edge; in a low window they are laid out anew for it.
            keyboard = 200
            assertEquals(without.map { it - BAR }, bottoms(), "$where, typing")
        }

    /** The keyboard covers the bar: a sheet in a pane ends at the keyboard's upper edge, not higher by the bar. */
    @Test
    fun aSheetInAPaneStandsOnTheBarOrOnTheKeyboard() = runDesktopComposeUiTest(width = 1280, height = 800) {
        var keyboard by mutableStateOf(0)
        setContent {
            PoctosTheme {
                FakeInsets(bar = BAR, keyboard = keyboard) {
                    ProvideLayoutClass(LayoutClass.EXPANDED) {
                        ShellScreen(withMachine, onIntent = {}) { route ->
                            if (route is Route.Machine) {
                                Overlay("Sheet", OverlayPlacement.BOTTOM_SHEET, onDismiss = {}, Modifier.testTag(SHEET)) { Text(SHEET) }
                            }
                        }
                    }
                }
            }
        }
        fun bottom() = onNodeWithTag(SHEET).fetchSemanticsNode().boundsInRoot.bottom
        assertEquals(800f - BAR, bottom())
        keyboard = 300
        waitForIdle()
        assertEquals(500f, bottom())
    }

    /** A machine opened from the list starts at its top; coming back to it from what it opened finds the place it was left at. */
    @Test
    fun aMachineOpenedAnewStartsAtItsTopAndBackKeepsItsPlace() = runDesktopComposeUiTest(width = 400, height = 400) {
        var state by mutableStateOf(withMachine)
        val log = Route.Logs(machine.cluster, machine.node, machine.hostname, controlPlane = false)
        setContent {
            PoctosTheme {
                ProvideLayoutClass(LayoutClass.COMPACT) {
                    ShellScreen(state, onIntent = {}, routeContent = { route ->
                        if (route is Route.Machine) {
                            Column(Modifier.testTag(MACHINE).verticalScroll(rememberScrollState())) {
                                repeat(50) { Text("line $it") }
                            }
                        }
                    })
                }
            }
        }
        onNodeWithText("line 49").performScrollTo()
        state = withMachine.copy(stack = withMachine.stack.push(log))
        waitForIdle()
        state = withMachine
        waitForIdle()
        onNodeWithText("line 49").assertIsDisplayed()
        state = ShellSamples.members
        waitForIdle()
        state = withMachine
        waitForIdle()
        onNodeWithText("line 0").assertIsDisplayed()
    }

    /** The layouts are other places of the composition; what a screen saved is found again in each, as Android saves it. */
    @Test
    fun whatAScreenSavedSurvivesATurnIntoEveryOtherLayout() = runDesktopComposeUiTest(width = 1280, height = 800) {
        val tester = RecreationTester(this)
        var layout by mutableStateOf(LayoutClass.EXPANDED)
        tester.setContent {
            PoctosTheme {
                ProvideLayoutClass(layout) {
                    ShellScreen(withMachine, onIntent = {}, routeContent = { route ->
                        val tag = if (route is Route.Machine) MACHINE else LIST
                        var taps by rememberSaveable { mutableStateOf(0) }
                        TextButton(onClick = { taps++ }, modifier = Modifier.testTag(tag)) { Text("$tag $taps") }
                    })
                }
            }
        }
        listOf(LIST, MACHINE).forEach { onNodeWithTag(it).performSemanticsAction(SemanticsActions.OnClick) }
        for (next in listOf(LayoutClass.MEDIUM, LayoutClass.EXPANDED, LayoutClass.COMPACT, LayoutClass.MEDIUM)) {
            tester.recreate { layout = next }
            onNodeWithText("$MACHINE 1").assertExists()
            if (next != LayoutClass.COMPACT) onNodeWithText("$LIST 1").assertExists()
        }
        // The same without a new activity, as a split screen that is dragged.
        for (next in listOf(LayoutClass.EXPANDED, LayoutClass.COMPACT, LayoutClass.MEDIUM)) {
            layout = next
            waitForIdle()
            onNodeWithText("$MACHINE 1").assertExists()
        }
        onNodeWithText("$LIST 1").assertExists()
    }

    /** A screen reader reads a pane to its end before the next, and both before the rail and the breadcrumb. */
    @Test
    fun eachPaneIsReadAsAWhole() = runDesktopComposeUiTest(width = 1280, height = 800) {
        setContent {
            PoctosTheme {
                ProvideLayoutClass(LayoutClass.EXPANDED) { ShellScreen(withMachine, onIntent = {}, routeContent = routeContent) }
            }
        }
        fun group(tag: String) = generateSequence(onNodeWithTag(tag).fetchSemanticsNode()) { it.parent }
            .first { it.config.getOrNull(SemanticsProperties.IsTraversalGroup) == true }
            .config[SemanticsProperties.TraversalIndex]
        assertTrue(group(LIST) < group(MACHINE))
        assertTrue(group(MACHINE) < 0f, "before everything without an index")
    }

    /**
     * A sheet stands in the pane of the screen that opened it. While it is open a screen reader reaches nothing beside or
     * below that pane either: not the other pane, the dock, the rail or the breadcrumb.
     */
    @Test
    fun besideASheetNothingIsReadAloud() = runDesktopComposeUiTest(width = 1280, height = 800) {
        var layout by mutableStateOf(LayoutClass.EXPANDED)
        var state by mutableStateOf(withMachine)
        var sheetOn by mutableStateOf<String?>(null)
        setContent {
            PoctosTheme {
                ProvideLayoutClass(layout) {
                    ShellScreen(state, onIntent = {}, emptyDetail = { Text(PLACEHOLDER, Modifier.testTag(PLACEHOLDER)) }) { route ->
                        routeContent(route)
                        val tag = if (route is Route.Machine) MACHINE else LIST
                        if (sheetOn == tag) Overlay("Sheet", OverlayPlacement.BOTTOM_SHEET, onDismiss = {}) { Text(SHEET) }
                    }
                }
            }
        }
        fun present(vararg tags: String) = tags.filter { onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() }
        val chrome = arrayOf(ContextTags.HOME, ContextTags.CLUSTER, ContextTags.railCluster("homelab"))
        for (next in LayoutClass.entries) {
            layout = next
            val panes = if (next == LayoutClass.COMPACT) listOf(MACHINE) else listOf(LIST, MACHINE)
            for (tag in panes) {
                sheetOn = tag
                waitForIdle()
                onNodeWithText(SHEET).assertExists()
                assertEquals(emptyList(), present(*chrome), "$next, a sheet on $tag")
                assertEquals(emptyList(), present(*(panes - tag).toTypedArray()), "$next, a sheet on $tag")
            }
            sheetOn = null
            waitForIdle()
            assertEquals(panes + ContextTags.HOME, present(LIST, MACHINE, ContextTags.HOME), "$next, closed")
        }
        state = ShellSamples.members
        sheetOn = LIST
        waitForIdle()
        assertEquals(emptyList(), present(PLACEHOLDER))
        sheetOn = null
        waitForIdle()
        assertEquals(listOf(PLACEHOLDER), present(PLACEHOLDER))
    }

    /**
     * The pane of an open sheet can become the first or the second one, by a window that is resized or a screen that closes
     * beside it: the sheet stays in reach, and what stands beside it out of it.
     */
    @Test
    fun aSheetIsReadWhereverItsPaneGoes() = runDesktopComposeUiTest(width = 1280, height = 800) {
        val log = Route.Logs(machine.cluster, machine.node, machine.hostname, controlPlane = false)
        val withLog = withMachine.copy(stack = withMachine.stack.push(log))
        var layout by mutableStateOf(LayoutClass.EXPANDED)
        var state by mutableStateOf(withLog)
        setContent {
            PoctosTheme {
                ProvideLayoutClass(layout) {
                    ShellScreen(state, onIntent = {}) { route ->
                        val tag = when (route) {
                            is Route.Machine -> MACHINE
                            is Route.Logs -> LOG
                            else -> LIST
                        }
                        TextButton(onClick = {}, modifier = Modifier.testTag(tag)) { Text(tag) }
                        if (tag == MACHINE) Overlay("Sheet", OverlayPlacement.BOTTOM_SHEET, onDismiss = {}) { Text(SHEET) }
                    }
                }
            }
        }
        fun assertOnlyTheSheetIsRead(where: String) {
            waitForIdle()
            assertEquals(1, onAllNodesWithText(SHEET).fetchSemanticsNodes().size, where)
            for (tag in listOf(LIST, LOG, ContextTags.HOME)) {
                assertEquals(0, onAllNodesWithTag(tag).fetchSemanticsNodes().size, "$where, $tag")
            }
        }
        assertOnlyTheSheetIsRead("the log beside it")
        state = withMachine
        assertOnlyTheSheetIsRead("the log closed")
        for (next in listOf(LayoutClass.COMPACT, LayoutClass.MEDIUM, LayoutClass.COMPACT, LayoutClass.EXPANDED)) {
            layout = next
            assertOnlyTheSheetIsRead("$next")
        }
    }

    private fun SemanticsNodeInteractionsProvider.assertShare(expected: Float) {
        val list = onNodeWithTag(ShellTags.PRIMARY_PANE).fetchSemanticsNode().size.width.toFloat()
        val beside = onNodeWithTag(ShellTags.SECONDARY_PANE).fetchSemanticsNode().size.width.toFloat()
        // Shares of the content area, without the rail; the divider takes a pixel from them.
        assertEquals(expected, list / (list + beside), absoluteTolerance = 0.01f)
    }

    private companion object {
        const val LIST = "stand-in-list"
        const val MACHINE = "stand-in-machine"
        const val LOG = "stand-in-log"
        const val PLACEHOLDER = "stand-in-placeholder"
        const val SHEET = "in the sheet"
        const val BAR = 56
    }
}
