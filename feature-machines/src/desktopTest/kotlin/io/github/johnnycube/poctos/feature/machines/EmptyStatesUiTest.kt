package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.CertificateKind
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.activity.BUTTON_PROGRESS_TAG
import io.github.johnnycube.poctos.ui.empty.EmptyStateTags
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The empty states of the member list, the pane beside it and a machine's areas: each says why it is empty and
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

    /**
     * A Retry or Refresh that asks again shows that it asks but stays enabled, so the keyboard focus on it
     * survives a refresh, an automatic one included; a tap while it asks sends nothing.
     */
    @Test
    fun retryAndRefreshStayEnabledAndFocusedWhileTheyAsk() {
        for ((idle, label) in listOf(MachineSamples.membersDenied to "Retry", MachineSamples.membersEmpty to "Refresh")) {
            val intents = mutableListOf<MembersIntent>()
            var state by mutableStateOf(idle)
            ScreenshotMatrix.render(compact, content = { MembersScreen(state, intents::add) }) {
                onNode(hasText(label) and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus)
                onNode(hasText(label) and hasClickAction()).assertIsFocused()

                state = idle.copy(refreshing = true)
                waitForIdle()
                onNode(hasText(label) and hasClickAction()).assertIsEnabled().assertIsFocused()
                onNodeWithTag(BUTTON_PROGRESS_TAG, useUnmergedTree = true).assertExists()
                onNode(hasText(label) and hasClickAction()).performClick()
                assertEquals(emptyList<MembersIntent>(), intents)

                state = idle
                waitForIdle()
                onNode(hasText(label) and hasClickAction()).assertIsEnabled().assertIsFocused().performClick()
                assertEquals(listOf<MembersIntent>(MembersIntent.Refresh), intents)
            }
        }
    }

    /** With the certificate notice below it, the block and the notice stay together, centred in the pane, and nothing overlaps. */
    @Test
    fun aRefusedListWithNoticesStaysCentredAboveThem() {
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.membersDeniedWithNotices, {}) }) {
            val root = onRoot().getBoundsInRoot()
            val block = onNodeWithTag(MembersTags.DENIED).getBoundsInRoot()
            val notices = onNodeWithTag(NoticeTags.NOTICES).getBoundsInRoot()
            assertTrue(notices.top >= block.bottom, "the notices sit below the block: $notices under $block")
            val rootHeight = (root.bottom - root.top).value
            assertTrue(((block.top + notices.bottom) / 2).value in rootHeight * 0.4f..rootHeight * 0.65f, "the pair is centred")
            onNodeWithTag(NoticeTags.certificate(CertificateKind.CLIENT)).assertExists()
        }
    }

    /** The refused list's block is centred in the space it has, as pock8s's state block, and its words are centred too. */
    @Test
    fun aRefusedListIsCentredInTheSpaceItHas() {
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.membersDenied, {}) }) {
            val root = onRoot().getBoundsInRoot()
            val block = onNodeWithTag(MembersTags.DENIED).getBoundsInRoot()
            val retry = onNode(hasText("Retry") and hasClickAction()).getBoundsInRoot()
            // Across: the button sits under the middle of the pane. Down: the block's middle is near the pane's, not at the top.
            assertTrue(((retry.left + retry.right) / 2 - (root.left + root.right) / 2).value in -2f..2f, "centred across")
            assertTrue(
                ((block.top + block.bottom) / 2).value in (root.bottom - root.top).value * 0.4f..(root.bottom - root.top).value * 0.65f,
                "centred down: $block in $root",
            )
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
