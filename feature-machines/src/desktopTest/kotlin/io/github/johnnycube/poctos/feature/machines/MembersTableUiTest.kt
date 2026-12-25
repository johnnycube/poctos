package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.ProvideLayoutClass
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.assertWhole
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The member list on medium and expanded windows is a table, as pock8s's resource list: a header
 * with the columns, one row per machine. Without the machine beside it the table takes the width; with it, medium
 * windows show the phone's rows and expanded ones a narrower table.
 */
class MembersTableUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
    private val medium = ScreenshotVariant(ScreenshotSize.MEDIUM, ScreenshotTheme.DARK)
    private val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK)

    private val narrowColumns = listOf(MemberColumn.STATUS, MemberColumn.HOSTNAME, MemberColumn.ROLE, MemberColumn.ADDRESSES)

    private fun ComposeUiTest.assertColumns(columns: List<MemberColumn>) {
        onNodeWithTag(MembersTags.HEADER).assertExists()
        MemberColumn.entries.forEach { column ->
            if (column in columns) {
                onNodeWithTag(MembersTags.header(column)).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            } else {
                onNodeWithTag(MembersTags.header(column)).assertDoesNotExist()
            }
        }
    }

    @Test
    fun aPhoneShowsRowsAndWiderWindowsATableWithAnnouncedHeaders() {
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.members, {}) }) {
            onNodeWithTag(MembersTags.HEADER).assertDoesNotExist()
        }
        ScreenshotMatrix.render(medium, content = { MembersScreen(MachineSamples.members, {}) }) {
            assertColumns(narrowColumns)
            // A status reason wraps in its cell instead of being cut, as a row's second line would be.
            assertWhole("nodeReady: kubelet is not healthy")
        }
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.members, {}) }) {
            assertColumns(MemberColumn.entries)
        }
    }

    /**
     * Beside a machine the list is narrower: on a medium window (about 320 dp) and on a 1280 dp tablet (about 450 dp) it
     * shows the rows, the open machine marked; on a larger tablet the table without the version.
     */
    @Test
    fun besideTheMachineTheTableNeedsItsRoom() {
        ScreenshotMatrix.render(medium, width = 324, content = { MembersScreen(MachineSamples.membersSelected, {}) }) {
            onNodeWithTag(MembersTags.HEADER).assertDoesNotExist()
            onNodeWithTag(MembersTags.member("talos-worker-2")).assert(hasStateDescription("Open"))
        }
        ScreenshotMatrix.render(expanded, width = 453, content = { MembersScreen(MachineSamples.membersSelected, {}) }) {
            onNodeWithTag(MembersTags.HEADER).assertDoesNotExist()
        }
        ScreenshotMatrix.render(expanded, width = 600, content = { MembersScreen(MachineSamples.membersSelected, {}) }) {
            assertColumns(narrowColumns)
            onNodeWithTag(MembersTags.member("talos-worker-2")).assert(hasStateDescription("Open"))
        }
    }

    /** A screen reader stops once per row and hears the machine in one sentence: the name, its status, then the rest. */
    @Test
    fun aTableRowIsReadAsOneSentence() {
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.members, {}) }) {
            assertEquals(
                "talos-worker-2, Warning: nodeReady: kubelet is not healthy, worker, 10.20.0.22, Talos (v1.14.7)",
                description(MembersTags.member("talos-worker-2")),
            )
            assertEquals("talos-worker-1, Asking, worker, 10.20.0.21, Talos (v1.14.7)", description(MembersTags.member("talos-worker-1")))
            assertEquals(
                "talos-cp-3, Unknown: Cannot be reached or verified, control plane, 10.20.0.13, Talos (v1.14.7)",
                description(MembersTags.member("talos-cp-3")),
            )
            assertEquals("talos-cp-1, Ready, control plane, 10.20.0.11, Talos (v1.14.7)", description(MembersTags.member("talos-cp-1")))
        }
    }

    private fun ComposeUiTest.description(tag: String): String? =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")

    @Test
    fun aHeaderSortsAndSaysHowTheListIsSorted() {
        val intents = mutableListOf<MembersIntent>()
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.members, intents::add) }) {
            assertEquals("Sorted ascending", stateOf(MembersTags.header(MemberColumn.ROLE)))
            assertEquals("Not sorted", stateOf(MembersTags.header(MemberColumn.HOSTNAME)))
            onNodeWithTag(MembersTags.header(MemberColumn.HOSTNAME)).performClick()
        }
        ScreenshotMatrix.render(expanded, content = {
            MembersScreen(MachineSamples.members.copy(sort = MemberSort(MemberColumn.STATUS, descending = true)), {})
        }) {
            assertEquals("Sorted descending", stateOf(MembersTags.header(MemberColumn.STATUS)))
        }
        assertEquals(listOf<MembersIntent>(MembersIntent.SortBy(MemberColumn.HOSTNAME)), intents)
    }

    private fun ComposeUiTest.stateOf(tag: String): String? =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    /** A phone has no header to sort by: the sort control above the rows does it, and says the order it keeps. */
    @Test
    fun onAPhoneTheSortControlChoosesTheColumn() {
        val intents = mutableListOf<MembersIntent>()
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.members, intents::add) }) {
            onNodeWithTag(MembersTags.SORT).performClick()
            onNodeWithTag(MembersTags.sortChoice(MemberColumn.STATUS)).performClick()
            onNodeWithTag(MembersTags.sortChoice(MemberColumn.STATUS)).assertDoesNotExist()
        }
        assertEquals(listOf<MembersIntent>(MembersIntent.SortBy(MemberColumn.STATUS)), intents)
    }

    /** The app's own few words for a machine out of reach stand whole on a narrow phone at twice the font size. */
    @Test
    fun theShortFailureNeverFolds() {
        val down = NodeStatus.Failed(TalosFailure.Unreachable("no route to host"))
        val state = MachineSamples.membersHealthy.copy(rows = MachineSamples.membersHealthy.rows.map { it.copy(status = down) })
        ScreenshotMatrix.render(compact, height = 3000, width = 320, fontScale = 2f, content = { MembersScreen(state, {}) }) {
            assertEquals(0, onAllNodesWithText("Show all", useUnmergedTree = true).fetchSemanticsNodes().size)
        }
    }

    /** The order is another one, so its top is what was asked for: the machine that was in view is anywhere now. */
    @Test
    fun aNewSortShowsTheTopOfTheList() {
        for (variant in listOf(compact, medium)) {
            val list = LazyListState()
            var state by mutableStateOf(MachineSamples.membersHealthy.copy(rows = MachineSamples.manyRows))
            val onIntent: (MembersIntent) -> Unit = { intent ->
                if (intent is MembersIntent.SortBy) {
                    val sort = state.sort.by(intent.column)
                    state = state.copy(sort = sort, rows = sort.sorted(state.rows))
                }
            }
            ScreenshotMatrix.render(variant, content = { MembersScreen(state, onIntent, listState = list) }) {
                fun scrolled() = list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0
                runOnIdle { list.requestScrollToItem(20) }
                waitForIdle()
                assertTrue(scrolled())
                // Another answer in the same order leaves the list where it is.
                state = state.copy(answers = state.answers + 1)
                waitForIdle()
                assertTrue(scrolled(), "$variant, after a refresh")
                if (variant == compact) {
                    onNodeWithTag(MembersTags.SORT).performClick()
                    onNodeWithTag(MembersTags.sortChoice(MemberColumn.HOSTNAME)).performClick()
                } else {
                    onNodeWithTag(MembersTags.header(MemberColumn.HOSTNAME)).performClick()
                }
                waitForIdle()
                assertFalse(scrolled(), "$variant, after a new sort")
            }
        }
    }

    /** A screen reader hears a node's failure as whole as Show all shows it, up to the gateway's 300 characters. */
    @Test
    fun aLongFailureIsReadWhole() {
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.membersLongFailure, {}) }) {
            val sentence = description(MembersTags.member("talos-cp-3")).orEmpty()
            assertTrue(MachineSamples.REFRESH_FAILURE_END in sentence, sentence)
        }
    }

    /** The chosen column says how it sorts and that choosing it again turns the order around. */
    @Test
    fun theSortSheetSaysThatChoosingAgainReverses() {
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.members, {}) }) {
            onNodeWithTag(MembersTags.SORT).performClick()
            onNodeWithTag(MembersTags.sortChoice(MemberColumn.ROLE), useUnmergedTree = true)
                .assert(hasAnyDescendant(hasText("Sorted ascending · choose again to reverse")))
        }
    }

    /** The direction follows the label, as in pock8s, so it does not read as a caret that folds the list. */
    @Test
    fun theSortDirectionFollowsTheLabel() {
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.members, {}) }) {
            val label = onNodeWithText("Sort: Role", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val control = onNodeWithTag(MembersTags.SORT).getUnclippedBoundsInRoot()
            assertTrue(control.right - label.right >= 16.dp, "the label ends at ${label.right}, the control at ${control.right}")
        }
    }

    /** A tablet turned while the sheet is open shows the table behind it: the sheet stays, and what is chosen counts. */
    @Test
    fun theSortSheetStaysThroughATurnOfTheTablet() = runDesktopComposeUiTest(width = 720, height = 900) {
        var layout by mutableStateOf(LayoutClass.COMPACT)
        setContent { PoctosTheme { ProvideLayoutClass(layout) { MembersScreen(MachineSamples.members, {}) } } }
        onNodeWithTag(MembersTags.SORT).performClick()
        onNodeWithTag(MembersTags.sortChoice(MemberColumn.ROLE)).assertExists()
        runOnIdle { layout = LayoutClass.MEDIUM }
        waitForIdle()
        onNodeWithTag(MembersTags.HEADER).assertExists()
        onNodeWithTag(MembersTags.sortChoice(MemberColumn.ROLE)).performClick()
        onNodeWithTag(MembersTags.sortChoice(MemberColumn.ROLE)).assertDoesNotExist()
        runOnIdle { layout = LayoutClass.COMPACT }
        waitForIdle()
        onNodeWithTag(MembersTags.sortChoice(MemberColumn.ROLE)).assertDoesNotExist()
    }

    /** The sort control stays out of the title, whose actions do not wrap: at twice the size on 320 dp all are on screen. */
    @Test
    fun atTwiceTheFontSizeOnAPhoneEveryActionIsOnScreen() {
        val phone = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.LIGHT)
        val content: @Composable (ScreenshotVariant) -> Unit = { MembersScreen(MachineSamples.members, {}) }
        ScreenshotMatrix.render(phone, width = 320, height = 1500, fontScale = 2f, content = content) {
            listOf(MembersTags.REFRESH, MembersTags.SORT).forEach { tag ->
                val bounds = onNodeWithTag(tag).getUnclippedBoundsInRoot()
                assertTrue(bounds.right <= 320.dp, "$tag ends at ${bounds.right}")
            }
        }
    }

    @Test
    fun headerCellsAndRowsAreAtLeast48dpHigh() {
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.members, {}) }) {
            val rows = MachineSamples.members.rows.map { MembersTags.member(it.member.hostname) }
            val tags = MemberColumn.entries.map(MembersTags::header) + rows
            tags.forEach { tag ->
                val bounds = onNodeWithTag(tag).getUnclippedBoundsInRoot()
                assertTrue(bounds.bottom - bounds.top >= 48.dp, "$tag is ${bounds.bottom - bounds.top} high")
            }
        }
    }

    /** Tab goes from the actions over the health through the header, left to right, into the rows, top to bottom. */
    @Test
    fun tabGoesThroughTheHeaderIntoTheRows() {
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.members, {}) }) {
            onNodeWithTag(MembersTags.REFRESH).performSemanticsAction(SemanticsActions.RequestFocus)
            val order = listOf(0, 1).map(NoticeTags::finding) + MemberColumn.entries.map(MembersTags::header) +
                listOf("talos-cp-1", "talos-cp-2").map(MembersTags::member)
            order.forEach { tag ->
                onRoot().performKeyInput { pressKey(Key.Tab) }
                onNodeWithTag(tag).assertIsFocused()
            }
        }
    }

    /** The arrow keys move between the rows of the table, as between any list's rows. */
    @Test
    fun arrowKeysMoveBetweenRows() {
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.members, {}) }) {
            onNodeWithTag(MembersTags.member("talos-cp-1")).performSemanticsAction(SemanticsActions.RequestFocus)
            onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            onNodeWithTag(MembersTags.member("talos-cp-2")).assertIsFocused()
            onRoot().performKeyInput { pressKey(Key.DirectionUp) }
            onNodeWithTag(MembersTags.member("talos-cp-1")).assertIsFocused()
        }
    }

    /** The arrow keys stop at the ends of the list: Up on the first row stays there, and so does Down on the last. */
    @Test
    fun arrowKeysStopAtTheEnds() {
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.members, {}) }) {
            onNodeWithTag(MembersTags.member("talos-cp-1")).performSemanticsAction(SemanticsActions.RequestFocus)
            onRoot().performKeyInput { pressKey(Key.DirectionUp) }
            onNodeWithTag(MembersTags.member("talos-cp-1")).assertIsFocused()
            onNodeWithTag(MembersTags.member("talos-worker-2")).performSemanticsAction(SemanticsActions.RequestFocus)
            onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            onNodeWithTag(MembersTags.member("talos-worker-2")).assertIsFocused()
        }
    }

    /**
     * Resizing switches between the phone's rows and the table: the list keeps its scroll position, because it stays
     * the same list. A recreation keeps it too.
     */
    @Test
    fun resizingAndRecreationKeepTheScrollPosition() = runDesktopComposeUiTest(width = 720, height = 300) {
        val many = MachineSamples.members.copy(rows = MachineSamples.manyRows)
        var layout by mutableStateOf(LayoutClass.COMPACT)
        var list: LazyListState? = null
        val recreation = RecreationTester(this)
        recreation.setContent {
            val listState = rememberLazyListState()
            list = listState
            PoctosTheme { ProvideLayoutClass(layout) { MembersScreen(many, {}, listState = listState) } }
        }
        // The row at the top, not the index: the table's sticky header is an item of the list the rows do not have.
        fun topRow() = list!!.layoutInfo.visibleItemsInfo.first { it.key != "header" && it.offset >= 0 }.key
        runOnIdle { kotlinx.coroutines.runBlocking { list!!.scrollToItem(12) } }
        val top = runOnIdle { topRow() }
        runOnIdle { layout = LayoutClass.MEDIUM }
        waitForIdle()
        onNodeWithTag(MembersTags.HEADER).assertExists()
        assertEquals(top, runOnIdle { topRow() })
        recreation.recreate()
        assertEquals(top, runOnIdle { topRow() })
        runOnIdle { layout = LayoutClass.COMPACT }
        waitForIdle()
        assertEquals(top, runOnIdle { topRow() })
    }

    /**
     * Twice the font size: on a medium window the table would break every name and address, so the list shows its rows,
     * which hold that size; an expanded window keeps a table. Every name and address is whole.
     */
    @Test
    fun atTwiceTheFontSizeNamesAreWhole() {
        val rows = MachineSamples.members.rows.map { it.member }
        ScreenshotMatrix.render(medium, height = 2400, fontScale = 2f, content = { MembersScreen(MachineSamples.members, {}) }) {
            onNodeWithTag(MembersTags.HEADER).assertDoesNotExist()
            assertWhole(*rows.map { it.hostname }.toTypedArray())
        }
        ScreenshotMatrix.render(expanded, height = 1600, fontScale = 2f, content = { MembersScreen(MachineSamples.members, {}) }) {
            assertColumns(narrowColumns)
            assertWhole(*rows.map { it.hostname }.toTypedArray())
            assertWhole(*rows.flatMap { it.addresses }.toTypedArray())
        }
    }
}
