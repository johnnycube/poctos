package io.github.johnnycube.poctos.feature.machines

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.empty.EmptyStateTags
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The empty states of the member list, the pane beside it and a machine's areas (Q117): each says why it is empty and
 * what helps, and a screen reader reads the title and the sentence as one heading.
 */
class EmptyStatesUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.LIGHT)
    private val medium = ScreenshotVariant(ScreenshotSize.MEDIUM, ScreenshotTheme.DARK)

    /** Nothing exists yet: discovery listed no machine. It says why, and Refresh asks again. */
    @Test
    fun aClusterWithoutMachinesSaysWhyAndRefreshes() {
        val intents = mutableListOf<MembersIntent>()
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.membersEmpty, intents::add) }) {
            onNodeWithTag(MembersTags.EMPTY).assertExists()
            onEmptyText().assertReads("No machines found", "Discovery lists no machines.")
            onNode(hasText("Refresh") and hasClickAction()).performClick()
            assertEquals(listOf<MembersIntent>(MembersIntent.Refresh), intents)
        }
    }

    /**
     * Not permitted: the roles refused the list. Its own block, as pock8s's forbidden list, never an empty state and never
     * "no machines": a heading, the role that reads, the server's words and Retry.
     */
    @Test
    fun aRefusedListIsItsOwnBlockWithTheRoleAndTheServersWords() {
        val intents = mutableListOf<MembersIntent>()
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.membersDenied, intents::add) }) {
            onNodeWithTag(EmptyStateTags.TEXT).assertDoesNotExist()
            onNodeWithTag(MembersTags.EMPTY).assertDoesNotExist()
            onNodeWithTag(MembersTags.DENIED).assertExists()
            onNode(hasText("No permission to list the machines") and isHeading()).assertExists()
            onNodeWithText("needs the os:reader role", substring = true).assertExists()
            onNodeWithText("not authorized", substring = true).assertExists()
            onNode(hasText("Retry") and hasClickAction()).performClick()
            assertEquals(listOf<MembersIntent>(MembersIntent.Refresh), intents)
        }
    }

    /** A Retry or Refresh that asks again is busy until the answer, so the tap is seen (review L3). */
    @Test
    fun retryAndRefreshShowThatTheyAsk() {
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.membersDenied.copy(refreshing = true), {}) }) {
            onNode(hasText("Retry") and hasClickAction()).assertIsNotEnabled()
        }
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.membersEmpty.copy(refreshing = true), {}) }) {
            onNode(hasText("Refresh") and hasClickAction()).assertIsNotEnabled()
        }
    }

    /** Any other failure keeps the failure block: an error never looks like an empty list. */
    @Test
    fun anErrorKeepsItsFailureBlock() {
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.membersFailed, {}) }) {
            onNodeWithTag(EmptyStateTags.TEXT).assertDoesNotExist()
            onNode(hasText("Retry") and hasClickAction()).assertExists()
        }
    }

    /** Beside the list: what opens there while machines are listed, and that there is none to open otherwise. */
    @Test
    fun thePaneBesideTheListSaysWhatOpensThere() {
        ScreenshotMatrix.render(medium, width = 440, content = { MachinePlaceholder(MachineSamples.members) }) {
            onEmptyText().assertReads("No machine open", "Choose a machine in the list")
        }
        ScreenshotMatrix.render(medium, width = 440, content = { MachinePlaceholder(MachineSamples.membersLoading) }) {
            onEmptyText().assertReads("No machine open", "Choose a machine in the list")
        }
        ScreenshotMatrix.render(medium, width = 440, content = { MachinePlaceholder(MachineSamples.membersEmpty) }) {
            onEmptyText().assertReads("No machine to open", "Discovery lists no machines")
        }
        ScreenshotMatrix.render(medium, width = 440, content = { MachinePlaceholder(MachineSamples.membersFailed) }) {
            onEmptyText().assertReads("No machine to open", "could not be read")
        }
    }

    /** A machine that lists none of a part says so in the part's place, a failure still in its own. */
    @Test
    fun anAreaWithNothingListedSaysSo() {
        ScreenshotMatrix.render(compact, content = { AreaScreen(MachineSamples.disksNone, {}) }) {
            onNodeWithTag(AreaTags.none("disk")).assertExists()
            onEmptyText().assertReads("No disks", "A machine in a container has none.")
        }
        val noMounts = MachineSamples.mounts.copy(content = AreaContent.Mounts(Outcome.Success(Shown.of(emptyList(), Mount::id))))
        ScreenshotMatrix.render(compact, content = { AreaScreen(noMounts, {}) }) {
            onEmptyText().assertReads("No mounts", "once its volumes are mounted")
        }
        ScreenshotMatrix.render(compact, height = 1600, content = { AreaScreen(MachineSamples.networkNoAddresses, {}) }) {
            onNodeWithTag(AreaTags.none("address")).assertExists()
            onNodeWithTag(AreaTags.none("link")).assertDoesNotExist()
            onEmptyText().assertReads("No addresses", "Refresh to ask again once its links have one")
        }
        val failed = MachineSamples.disks.copy(content = AreaContent.Disks(Outcome.Failure(TalosFailure.Timeout)))
        ScreenshotMatrix.render(compact, content = { AreaScreen(failed, {}) }) {
            onNodeWithTag(AreaTags.none("disk")).assertDoesNotExist()
        }
    }

    private fun SemanticsNodeInteractionsProvider.onEmptyText(): SemanticsNodeInteraction =
        onNodeWithTag(EmptyStateTags.TEXT)

    /** The merged node: the title and the sentence, in that order, read as one stop that is a heading. */
    private fun SemanticsNodeInteraction.assertReads(title: String, sentence: String) {
        val config = fetchSemanticsNode().config
        val texts = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertEquals(2, texts.size, "the title and the sentence: $texts")
        assertEquals(title, texts[0])
        assertTrue(sentence in texts[1], "\"$sentence\" in \"${texts[1]}\"")
        assertTrue(config.contains(SemanticsProperties.Heading), "the empty state is a heading")
    }
}
