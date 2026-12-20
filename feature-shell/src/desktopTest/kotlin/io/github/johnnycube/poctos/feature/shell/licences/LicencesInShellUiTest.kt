package io.github.johnnycube.poctos.feature.shell.licences

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.johnnycube.poctos.feature.shell.ShellIntent
import io.github.johnnycube.poctos.feature.shell.ShellSamples
import io.github.johnnycube.poctos.feature.shell.ShellScreen
import io.github.johnnycube.poctos.feature.shell.ShellState
import io.github.johnnycube.poctos.feature.shell.ShellTags
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.ProvideLayoutClass
import io.github.johnnycube.poctos.ui.testing.focusedControl
import io.github.johnnycube.poctos.ui.testing.press
import io.github.johnnycube.poctos.ui.testing.walkByTab
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The licence routes as the shell lays them out: the real screens in the real panes, on a stack that Back, Esc and the
 * arrow all pop (the same behaviour as the machine beside its list).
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
                        is Route.LicenceText -> LicenceTextScreen(LicenceFiles.text(route.entry), {
                            if (it ==
                                LicenceTextIntent.Back
                            ) {
                                onIntent(ShellIntent.Back)
                            }
                        })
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
        onNodeWithTag(LicencesTags.TEXT_BACK).assertIsNotDisplayed()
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

    /** By keyboard alone: every row in order, a text that the keys scroll, and back on the row that opened it. */
    @Test
    fun theListAndATextAreWalkedByKeyboard() {
        for ((layout, width) in listOf(LayoutClass.COMPACT to 400, LayoutClass.MEDIUM to 700, LayoutClass.EXPANDED to 1280)) {
            stack = DrillStack(Route.Home).push(Route.Licences)
            runDesktopComposeUiTest(width = width, height = 860) {
                setContent { Shell(layout) }
                waitForIdle()
                val ids = LicenceCatalogue.sections(LicenceFiles.entries).flatMap { it.entries }.map { it.id }
                val rows = ids.map(LicencesTags::row)
                assertEquals(listOf(LicencesTags.BACK) + rows, walkByTab(max = 200).take(rows.size + 1), "$layout")

                val row = LicencesTags.row("jetbrains-mono")
                // From the end of the long list Tab comes round to the first row in view; Shift with Tab goes up from there.
                repeat(200) { if (focusedControl() != row) press(Key.Tab, shift = true) }
                assertEquals(row, focusedControl(), "$layout")
                press(Key.Enter)
                assertEquals(Route.LicenceText("jetbrains-mono"), stack.top)
                val back = onNodeWithTag(LicencesTags.TEXT_BACK)
                back.assertIsDisplayed()
                // On an expanded window the list stays beside the text, and Tab goes on to it.
                repeat(200) { if (focusedControl() != LicencesTags.TEXT_BACK) press(Key.Tab) }
                assertEquals(LicencesTags.TEXT_BACK, focusedControl())
                press(Key.PageDown)
                press(Key.PageDown)
                back.assertIsNotDisplayed()
                press(Key.DirectionDown)
                press(Key.MoveHome)
                back.assertIsDisplayed()
                press(Key.Escape)
                assertEquals(Route.Licences, stack.top)
                if (layout != LayoutClass.EXPANDED) assertEquals(row, focusedControl(), "$layout")
            }
        }
    }
}
