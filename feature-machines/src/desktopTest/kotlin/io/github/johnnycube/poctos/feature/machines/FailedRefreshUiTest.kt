package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.swipeUp
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A refresh of the list that got no answer: it is seen wherever the list stands, and no machine reads as if it were well. */
@OptIn(ExperimentalTestApi::class)
class FailedRefreshUiTest {
    private val healthy = MachineSamples.membersBridge
    private var members by mutableStateOf(healthy)
    private val list = LazyListState()

    private fun shown(width: Int, height: Int = 800, block: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, height) {
        setContent { PoctosTheme { MembersScreen(members, {}, listState = list) } }
        waitForIdle()
        block()
    }

    private fun ComposeUiTest.refreshFails(failure: TalosFailure = TalosFailure.Timeout) {
        members = members.copy(refreshing = true)
        waitForIdle()
        members = members.copy(refreshing = false, failure = failure, answers = 1)
        waitForIdle()
    }

    @Test
    fun aListAtItsTopShowsTheFailure() = shown(400) {
        refreshFails()
        onNodeWithText("The node did not answer in time.", substring = true).assertIsDisplayed()
        onNodeWithText(HEADER).assertIsDisplayed()
    }

    /** A list longer than the window holds its first item by its key, so a failure put in before it came in above the edge. */
    @Test
    fun aLongListAtItsTopShowsTheFailure() {
        members = healthy.copy(rows = MachineSamples.manyRows)
        shown(400) {
            refreshFails()
            onNodeWithText("The node did not answer in time.", substring = true).assertIsDisplayed()
        }
    }

    /** Also where nothing else stands above the machines, so that the first item is a row. */
    @Test
    fun aListWithoutNoticesShowsItToo() {
        members = healthy.copy(bridge = null, rows = MachineSamples.manyRows, failure = null)
        shown(400) {
            refreshFails()
            onNodeWithText("The node did not answer in time.", substring = true).assertIsDisplayed()
        }
    }

    /** The place of a reader is kept, and the header says it. */
    @Test
    fun aScrolledListStaysAndTheHeaderSaysIt() {
        members = healthy.copy(rows = MachineSamples.manyRows)
        shown(400) {
            onRoot().performTouchInput { swipeUp(startY = bottom - 10, endY = top + 200) }
            waitForIdle()
            val row = "talos-" + list.layoutInfo.visibleItemsInfo[2].key.toString().removePrefix("member:")
            val before = onNodeWithText(row, useUnmergedTree = true).getUnclippedBoundsInRoot().top
            val header = onNodeWithTag(MembersTags.SORT).getUnclippedBoundsInRoot().top
            refreshFails()
            onNodeWithText(HEADER).assertIsDisplayed()
            // Down by the header's line alone.
            val moved = onNodeWithTag(MembersTags.SORT).getUnclippedBoundsInRoot().top - header
            onNodeWithText(row, useUnmergedTree = true).assertTopPositionInRootIsEqualTo(before + moved)
        }
    }

    /** A second failure is no news: it does not take the reader back to the top. */
    @Test
    fun aFailureThatStaysMovesNothing() {
        members = healthy.copy(rows = MachineSamples.manyRows)
        shown(400) {
            refreshFails()
            onRoot().performTouchInput { swipeUp(startY = bottom - 10, endY = top + 200) }
            waitForIdle()
            val at = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
            refreshFails(TalosFailure.Unreachable("x"))
            assertEquals(at, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset)
        }
    }

    @Test
    fun noRowReadsAsReadyOnAPhoneOrInATable() = listOf(400, 1100).forEach { width ->
        members = healthy
        shown(width, height = 1200) {
            refreshFails()
            onAllNodesWithText("Ready", useUnmergedTree = true).fetchSemanticsNodes().let { assertEquals(0, it.size, "$width") }
            val rows = onAllNodesWithText("Last answer: Ready", useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(members.rows.size, rows.size, "$width")
            onNodeWithContentDescription("talos-cp-1, Last answer: Ready, control plane", substring = true).assertExists()
        }
    }

    /** What was wrong before is still worth knowing; a machine that said nothing has no last answer. */
    @Test
    fun theLastAnswerKeepsItsReason() {
        members = MachineSamples.members
        shown(400, height = 1400) {
            refreshFails()
            onNodeWithContentDescription("Last answer: Warning: nodeReady: kubelet is not healthy", substring = true).assertExists()
            onNodeWithContentDescription("talos-cp-3, Unknown", substring = true).assertExists()
            onNodeWithContentDescription("talos-worker-1, No answer yet", substring = true).assertExists()
            assertTrue(onAllNodesWithText("Asking", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        }
    }

    private companion object {
        const val HEADER = "The last refresh failed. The machines show their last answers."
    }
}
