package io.github.johnnycube.poctos.feature.shell.licences

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.johnnycube.poctos.feature.shell.ShellIntent
import io.github.johnnycube.poctos.feature.shell.ShellScreen
import io.github.johnnycube.poctos.feature.shell.ShellSamples
import io.github.johnnycube.poctos.feature.shell.ShellState
import io.github.johnnycube.poctos.feature.shell.ShellTags
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.ProvideLayoutClass
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The licence routes as the shell lays them out: the real screens in the real panes, on a stack that Back, Esc and the
 * arrow all pop (P2-20: the same behaviour as the machine beside its list).
 */
@OptIn(ExperimentalTestApi::class)
class LicencesInShellUiTest {
    private var stack by mutableStateOf(DrillStack(Route.Home).push(Route.Licences))

    private fun open(id: String) {
        val route = Route.LicenceText(id)
        stack = if (stack.top is Route.LicenceText) stack.replaceTop(route) else stack.push(route)
    }

    private val onIntent: (ShellIntent) -> Unit = { if (it == ShellIntent.Back && stack.canPop) stack = stack.pop() }

    @Composable
    private fun Shell(layout: LayoutClass) {
        PoctosTheme {
            ProvideLayoutClass(layout) {
                ShellScreen(ShellState(ready = true, clusters = ShellSamples.rows, stack = stack), onIntent) { route ->
                    when (route) {
                        Route.Licences -> LicencesScreen(
                            LicencesState(LicenceFiles.list.list, (stack.top as? Route.LicenceText)?.entry),
                            { intent -> if (intent is LicencesIntent.Open) open(intent.id) else onIntent(ShellIntent.Back) },
                        )
                        is Route.LicenceText -> LicenceTextScreen(LicenceFiles.text(route.entry), { if (it == LicenceTextIntent.Back) onIntent(ShellIntent.Back) })
                        else -> Unit
                    }
                }
            }
        }
    }

    @Test
    fun onAnExpandedWindowTheTextIsBesideTheListAndAnotherRowReplacesIt() = runDesktopComposeUiTest(width = 1280, height = 800) {
        setContent { Shell(LayoutClass.EXPANDED) }
        open("wire")
        onNodeWithTag(ShellTags.SECONDARY_PANE).assertExists()
        onNodeWithTag(LicencesTags.TEXT_LIST).assertIsDisplayed()
        onNodeWithTag(LicencesTags.LIST).assertIsDisplayed()
        open("talos-protos")
        assertEquals(DrillStack(Route.Home, listOf(Route.Licences, Route.LicenceText("talos-protos"))), stack)
    }

    @Test
    fun onACompactWindowTheListAndTheTextAreOneAtATime() = runDesktopComposeUiTest(width = 400, height = 860) {
        setContent { Shell(LayoutClass.COMPACT) }
        open("wire")
        onNodeWithTag(LicencesTags.TEXT_LIST).assertIsDisplayed()
        onNodeWithTag(LicencesTags.LIST).assertDoesNotExist()
    }

    @Test
    fun escAndTheArrowBothGoBackThroughTheStack() = runDesktopComposeUiTest(width = 400, height = 860) {
        setContent { Shell(LayoutClass.COMPACT) }
        open("wire")
        onNodeWithTag(LicencesTags.TEXT_BACK).performClick()
        assertEquals(Route.Licences, stack.top)
        open("wire")
        onRoot().performKeyInput { pressKey(Key.Escape) }
        assertEquals(Route.Licences, stack.top)
        onNodeWithTag(LicencesTags.BACK).performClick()
        assertEquals(Route.Home, stack.top)
    }

    @Test
    fun theListKeepsItsPlaceAfterATextClosesAndANewTextStartsAtTheTop() = runDesktopComposeUiTest(width = 400, height = 860) {
        setContent { Shell(LayoutClass.COMPACT) }
        onNodeWithTag(LicencesTags.LIST).performScrollToKey("entry-bouncycastle")
        onNodeWithTag(LicencesTags.row("bouncycastle")).assertIsDisplayed()
        open("jetbrains-mono")
        onNodeWithTag(LicencesTags.TEXT_LIST).performScrollToKey("file-NerdFonts-LICENSE.txt")
        onNodeWithTag(LicencesTags.TEXT_BACK).assertDoesNotExist()
        onRoot().performKeyInput { pressKey(Key.Escape) }
        // Not scrolled back to the top: the row far down the list is still where it was.
        onNodeWithTag(LicencesTags.row("bouncycastle")).assertIsDisplayed()
        open("wire")
        onNodeWithTag(LicencesTags.TEXT_BACK).assertIsDisplayed()
        onNodeWithTag(LicencesTags.file("Apache-2.0.txt")).assertIsDisplayed()
    }

    /** A text opened again resumes where it was, a text opened for the first time starts at the top. */
    @Test
    fun aTextOpenedAgainResumesAndANewOneStartsAtTheTop() = runDesktopComposeUiTest(width = 400, height = 860) {
        setContent { Shell(LayoutClass.COMPACT) }
        open("jetbrains-mono")
        onNodeWithTag(LicencesTags.TEXT_LIST).performScrollToKey("file-JetBrainsMonoNerdFont-NOTICE.txt")
        onNodeWithTag(LicencesTags.file("JetBrainsMonoNerdFont-NOTICE.txt")).assertIsDisplayed()
        onRoot().performKeyInput { pressKey(Key.Escape) }
        open("jetbrains-mono")
        onNodeWithTag(LicencesTags.file("JetBrainsMonoNerdFont-NOTICE.txt")).assertIsDisplayed()
        onRoot().performKeyInput { pressKey(Key.Escape) }
        open("wire")
        onNodeWithTag(LicencesTags.TEXT_BACK).assertIsDisplayed()
        onNodeWithTag(LicencesTags.file("Apache-2.0.txt")).assertIsDisplayed()
    }
}
