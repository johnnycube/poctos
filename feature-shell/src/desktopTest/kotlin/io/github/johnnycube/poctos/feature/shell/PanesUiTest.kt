package io.github.johnnycube.poctos.feature.shell

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.ProvideLayoutClass
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test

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

    private companion object {
        const val LIST = "stand-in-list"
        const val MACHINE = "stand-in-machine"
    }
}
