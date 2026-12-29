package io.github.johnnycube.poctos.feature.shell.licences

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LicencesUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
    private val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.LIGHT)

    @Test
    fun aRowSaysTheNameAndTheLicenceAndOpensItsTexts() {
        val intents = mutableListOf<LicencesIntent>()
        ScreenshotMatrix.render(compact, content = { LicencesScreen(LicenceFiles.list, intents::add) }) {
            onNodeWithTag(LicencesTags.BACK).performClick()
            assertEquals(listOf<LicencesIntent>(LicencesIntent.Back), intents)
            intents.clear()
            onNodeWithTag(LicencesTags.LIST).performScrollToKey("entry-bouncycastle")
            val row = onNodeWithTag(LicencesTags.row("bouncycastle"))
            row.assertHasClickAction()
            row.assertTextContains("Bouncy Castle", substring = true)
            row.assertTextContains("MIT License", substring = true)
            row.performClick()
            assertEquals(listOf<LicencesIntent>(LicencesIntent.Open("bouncycastle")), intents)
        }
    }

    @Test
    fun theListNamesTheFontsTheGlyphSetsAndBouncyCastleWireAndTheProtocolDefinitions() {
        ScreenshotMatrix.render(compact, content = { LicencesScreen(LicenceFiles.list, {}) }) {
            val list = onNodeWithTag(LicencesTags.LIST)
            listOf("Atkinson Hyperlegible Next", "Octicons", "Bouncy Castle", "Wire", "Talos protocol definitions").forEach { name ->
                list.performScrollToKey("entry-" + LicenceFiles.entries.first { it.name == name }.id)
                onNodeWithText(name).assertIsDisplayed()
            }
        }
    }

    @Test
    fun theHeadingsAreHeadingsForAScreenReader() {
        ScreenshotMatrix.render(compact, content = { LicencesScreen(LicenceFiles.list, {}) }) {
            val headings = onAllHeadings()
            assertTrue(
                headings.containsAll(listOf("Licences", "This app", "Fonts", "Glyph sets in the monospace font")),
                headings.toString(),
            )
        }
    }

    @Test
    fun aTextIsShownWholeFromItsFirstLineToItsLast() {
        ScreenshotMatrix.render(compact, content = { LicenceTextScreen(LicenceFiles.text("talos-protos"), {}) }) {
            onNodeWithText("Mozilla Public License Version 2.0", substring = true).assertIsDisplayed()
            onNodeWithTag(LicencesTags.TEXT_LIST).performScrollToKey(
                "block-MPL-2.0.txt-" + (
                    LicenceBlocks.of(
                        LicenceFiles.files.first {
                            it.name == "MPL-2.0.txt"
                        }.readText(),
                    ).size - 1
                    ),
            )
            onNodeWithText("This Source Code Form is \"Incompatible With Secondary Licenses\"", substring = true).assertExists()
        }
    }

    @Test
    fun anEntryWithTwoTextsShowsBothUnderTheirFileNames() {
        ScreenshotMatrix.render(compact, content = { LicenceTextScreen(LicenceFiles.text("material-design-icons"), {}) }) {
            onNodeWithTag(LicencesTags.file("MaterialDesignIcons-LICENSE.txt")).assertIsDisplayed()
            onNodeWithTag(LicencesTags.TEXT_LIST).performScrollToKey("file-Apache-2.0.txt")
            onNodeWithTag(LicencesTags.file("Apache-2.0.txt")).assertIsDisplayed()
        }
    }

    @Test
    fun aTextTheApkLacksIsSaidInItsPlaceAndTheRestIsStillShown() {
        val entry = LicenceFiles.entry("material-design-icons")
        val state = LicenceTextState.Ready(entry, listOf(LicenceBody("Gone.txt", null), LicenceBody("Apache-2.0.txt", "Apache License")))
        val intents = mutableListOf<LicenceTextIntent>()
        ScreenshotMatrix.render(compact, content = { LicenceTextScreen(state, intents::add) }) {
            onNodeWithText("This licence text could not be read from the app. Reinstalling poctos restores it.").assertIsDisplayed()
            onNodeWithText("Apache License").assertExists()
            onNodeWithTag(LicencesTags.TEXT_MISSING).assertIsDisplayed()
            onNodeWithTag(LicencesTags.RETRY).performClick()
            assertEquals(listOf<LicenceTextIntent>(LicenceTextIntent.Retry), intents)
        }
    }

    /** A screen reader names the part, then what it is, then its licence. */
    @Test
    fun aRowReadsNameNoteThenLicence() {
        ScreenshotMatrix.render(compact, content = { LicencesScreen(LicenceFiles.list, {}) }) {
            onNodeWithTag(LicencesTags.LIST).performScrollToKey("entry-atkinson-next")
            val texts = onNodeWithTag(LicencesTags.row("atkinson-next")).fetchSemanticsNode().config[SemanticsProperties.Text].map {
                it.text
            }
            assertEquals(listOf("Atkinson Hyperlegible Next", "The text face of the app.", "SIL Open Font License 1.1"), texts)
        }
    }

    @Test
    fun anUnreadableIndexOffersRetry() {
        val intents = mutableListOf<LicencesIntent>()
        ScreenshotMatrix.render(compact, content = { LicencesScreen(LicencesState(LicenceList.Unavailable), intents::add) }) {
            onNodeWithText("The list of licences could not be read from the app. Reinstalling poctos restores it.").assertIsDisplayed()
            onNodeWithTag(LicencesTags.RETRY).performClick()
            assertEquals(listOf<LicencesIntent>(LicencesIntent.Retry), intents)
        }
        val textIntents = mutableListOf<LicenceTextIntent>()
        ScreenshotMatrix.render(compact, content = { LicenceTextScreen(LicenceTextState.Unavailable, textIntents::add) }) {
            onNodeWithTag(LicencesTags.RETRY).performClick()
            assertEquals(listOf<LicenceTextIntent>(LicenceTextIntent.Retry), textIntents)
        }
    }

    @Test
    fun backIsTheArrowAndTheStatesWithoutAListSayWhy() {
        val backs = mutableListOf<LicenceTextIntent>()
        ScreenshotMatrix.render(compact, content = { LicenceTextScreen(LicenceFiles.text("wire"), backs::add) }) {
            onNodeWithTag(LicencesTags.TEXT_BACK).performClick()
            assertEquals(listOf<LicenceTextIntent>(LicenceTextIntent.Back), backs)
        }
        ScreenshotMatrix.render(compact, content = { LicencesScreen(LicencesState(LicenceList.Loading), {}) }) {
            onNodeWithText("Loading the list").assertIsDisplayed()
        }
        ScreenshotMatrix.render(compact, content = { LicenceTextScreen(LicenceTextState.Loading, {}) }) {
            onNodeWithText("Loading the text").assertIsDisplayed()
        }
        ScreenshotMatrix.render(compact, content = { LicenceTextScreen(LicenceTextState.Unknown, {}) }) {
            onNodeWithText("This entry is not in the list of licences of this version of poctos.").assertIsDisplayed()
        }
    }

    @Test
    fun twiceTheFontOnA320PhoneKeepsEveryRowReadableAndTheTextScrolls() {
        ScreenshotMatrix.render(compact, height = 900, width = 320, fontScale = 2f, content = { LicencesScreen(LicenceFiles.list, {}) }) {
            onNodeWithTag(LicencesTags.LIST).performScrollToKey("entry-jetbrains-mono")
            onNodeWithText("SIL OFL 1.1 and MIT").assertIsDisplayed()
            onNodeWithTag(LicencesTags.LIST).performScrollToKey("entry-bouncycastle")
            onNodeWithTag(LicencesTags.row("bouncycastle")).assertIsDisplayed()
        }
        ScreenshotMatrix.render(compact, height = 900, width = 320, fontScale = 2f, content = {
            LicenceTextScreen(LicenceFiles.text("jetbrains-mono"), {})
        }) {
            onNodeWithTag(LicencesTags.TEXT_LIST).performScrollToKey("file-NerdFonts-LICENSE.txt")
            onNodeWithTag(LicencesTags.file("NerdFonts-LICENSE.txt")).assertIsDisplayed()
            onNodeWithTag(LicencesTags.TEXT_LIST).performScrollToKey("file-JetBrainsMonoNerdFont-NOTICE.txt")
            onNodeWithTag(LicencesTags.file("JetBrainsMonoNerdFont-NOTICE.txt")).assertIsDisplayed()
        }
    }

    @Test
    fun onATabletTheListKeepsToAReadableWidth() {
        ScreenshotMatrix.render(expanded, content = { LicencesScreen(LicenceFiles.list, {}) }) {
            val widest = onNodeWithTag(LicencesTags.LIST).fetchSemanticsNode().children.maxOf { it.boundsInRoot.right }
            assertTrue(widest <= 720, "A row ends at $widest px at density 1")
        }
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionsProvider.onAllHeadings(): List<String> =
        onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading), useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.Text)?.joinToString("").orEmpty() }
}
