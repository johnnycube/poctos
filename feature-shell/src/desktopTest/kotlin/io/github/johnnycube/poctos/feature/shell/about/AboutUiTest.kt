package io.github.johnnycube.poctos.feature.shell.about

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.LinkAnnotation
import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.feature.shell.ShellIntent
import io.github.johnnycube.poctos.feature.shell.ShellSamples
import io.github.johnnycube.poctos.feature.shell.ShellScreen
import io.github.johnnycube.poctos.feature.shell.ShellState
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AboutUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
    private val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.LIGHT)
    private val state = AboutState("1.0.0")

    /** A link is one in the text itself, so a screen reader says "link"; its text is the whole address. */
    @Test
    fun everyLinkIsALinkThatShowsItsAddressAndOpensIt() {
        val intents = mutableListOf<AboutIntent>()
        ScreenshotMatrix.render(compact, content = { AboutScreen(state, intents::add) }) {
            WebLink.entries.forEach { link ->
                val node = onNodeWithTag(AboutTags.link(link)).performScrollTo()
                val text = node.fetchSemanticsNode().config[SemanticsProperties.Text].single()
                val annotation = text.getLinkAnnotations(0, text.length).single()
                assertTrue(annotation.item is LinkAnnotation.Clickable, "nothing but the app's own way out opens it")
                assertEquals(link.address, text.text.substring(annotation.start, annotation.end))
                node.performFirstLinkClick()
            }
        }
        assertEquals(WebLink.entries.map { AboutIntent.OpenLink(it) }, intents.toList())
    }

    /** The label and the space around the text count as well: a touch target as high as any other, one tap, one intent. */
    @Test
    fun theWholeRowOfALinkTakesATouchOnce() {
        val intents = mutableListOf<AboutIntent>()
        ScreenshotMatrix.render(compact, content = { AboutScreen(state, intents::add) }) {
            // To the end of the page: scrolled to itself, the text stands at the window's edge and the space below it outside.
            onNodeWithTag(AboutTags.LICENCES).performScrollTo()
            val node = onNodeWithTag(AboutTags.link(WebLink.WEBSITE)).assertIsDisplayed()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            listOf(
                Offset(bounds.left + 4, bounds.center.y),
                Offset(380f, bounds.center.y),
                Offset(bounds.right - 10, bounds.center.y),
                Offset(bounds.left + 4, bounds.center.y - 23),
                Offset(bounds.left + 4, bounds.center.y + 23),
            ).forEach { position ->
                intents.clear()
                onRoot().performTouchInput {
                    down(position)
                    up()
                }
                waitForIdle()
                assertEquals(listOf<AboutIntent>(AboutIntent.OpenLink(WebLink.WEBSITE)), intents.toList(), "at $position")
            }
        }
    }

    /** The order a screen reader goes through, and what it calls a heading. */
    @Test
    fun theScreenReadsInItsOrderWithItsHeadings() {
        ScreenshotMatrix.render(compact, content = { AboutScreen(state, {}) }) {
            assertEquals(
                listOf("About", "poctos", "1.0.0", "Why poctos exists", "The library", "Who makes it", "Links", "Licences"),
                textsInOrder().filter { it.length < 20 },
            )
            val headings = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).fetchSemanticsNodes().map {
                it.texts().joinToString(" ")
            }
            assertEquals(listOf("About", "poctos 1.0.0", "Why poctos exists", "The library", "Who makes it", "Links"), headings)
        }
    }

    @Test
    fun theLicencesAreARowAndTheArrowGoesBack() {
        val intents = mutableListOf<AboutIntent>()
        ScreenshotMatrix.render(compact, content = { AboutScreen(state, intents::add) }) {
            val licences = onNodeWithTag(AboutTags.LICENCES).performScrollTo()
            assertEquals(Role.Button, licences.fetchSemanticsNode().config[SemanticsProperties.Role])
            licences.performClick()
            onNodeWithTag(AboutTags.BACK).performScrollTo().performClick()
        }
        assertEquals(listOf(AboutIntent.OpenLicences, AboutIntent.Back), intents.toList())
    }

    @Test
    fun aLinkThatDidNotOpenSaysSoPolitely() {
        ScreenshotMatrix.render(compact, content = { AboutScreen(state.copy(notOpened = WebLink.LIBRARY), {}) }) {
            val notice = onNodeWithTag(AboutTags.NOT_OPENED).performScrollTo().assertIsDisplayed().fetchSemanticsNode()
            assertEquals(LiveRegionMode.Polite, notice.config[SemanticsProperties.LiveRegion])
            assertEquals(listOf("The address could not be opened."), notice.texts())
            val texts = textsInOrder()
            assertEquals(texts.indexOfFirst { it.startsWith("The library: ") } + 1, texts.indexOf(notice.texts().single()))
        }
    }

    /** Tab reaches every link and the licences, in order, and Enter opens the one with the focus. */
    @Test
    fun aKeyboardReachesTheLinksInOrder() {
        val intents = mutableListOf<AboutIntent>()
        ScreenshotMatrix.render(compact, content = { AboutScreen(state, intents::add) }) {
            repeat(WebLink.entries.size + 2) {
                onRoot().performKeyInput { pressKey(Key.Tab) }
                waitForIdle()
                onRoot().performKeyInput { pressKey(Key.Enter) }
                waitForIdle()
            }
        }
        val links: List<AboutIntent> = WebLink.entries.map { AboutIntent.OpenLink(it) }
        assertEquals(listOf(AboutIntent.Back) + links + AboutIntent.OpenLicences, intents.toList())
    }

    /** Esc in the shell pops About as it pops any other level. */
    @Test
    fun escLeavesAbout() {
        var stack by mutableStateOf(DrillStack(Route.Home).push(Route.About))
        val onIntent: (ShellIntent) -> Unit = { if (it == ShellIntent.Back) stack = stack.pop() }
        ScreenshotMatrix.render(compact, content = {
            ShellScreen(ShellState(ready = true, clusters = ShellSamples.rows, stack = stack), onIntent) { AboutScreen(state, {}) }
        }) {
            onNodeWithTag(AboutTags.SCREEN).assertIsDisplayed()
            onRoot().performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            assertEquals(Route.Home, stack.top)
            onNodeWithTag(AboutTags.SCREEN).assertDoesNotExist()
        }
    }

    @Test
    fun onATabletTheLinesKeepToAReadableWidth() {
        ScreenshotMatrix.render(expanded, content = { AboutScreen(state, {}) }) {
            val widest = onNodeWithTag(AboutTags.SCREEN).fetchSemanticsNode().children.maxOf { it.boundsInRoot.right }
            assertTrue(widest <= 560, "A line ends at $widest px at density 1")
        }
    }
}

private fun SemanticsNode.texts(): List<String> = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

/** Every text of the screen from top to bottom, as it is composed and as a screen reader goes through it. */
internal fun SemanticsNodeInteractionsProvider.textsInOrder(): List<String> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes().flatMap { it.texts() }
