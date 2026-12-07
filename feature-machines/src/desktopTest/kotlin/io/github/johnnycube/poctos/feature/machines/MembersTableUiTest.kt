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
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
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
import kotlin.test.assertTrue

/**
 * The member list on medium and expanded windows is a table, as pock8s's resource list (owner decision Q50): a header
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
            onNodeWithTag(MembersTags.member("talos-worker-2")).assertIsSelected()
        }
        ScreenshotMatrix.render(expanded, width = 453, content = { MembersScreen(MachineSamples.membersSelected, {}) }) {
            onNodeWithTag(MembersTags.HEADER).assertDoesNotExist()
        }
        ScreenshotMatrix.render(expanded, width = 600, content = { MembersScreen(MachineSamples.membersSelected, {}) }) {
            assertColumns(narrowColumns)
            onNodeWithTag(MembersTags.member("talos-worker-2")).assertIsSelected()
        }
    }

    /** A screen reader stops once per row and hears the machine in one sentence, name first, then the status. */
    @Test
    fun aTableRowIsReadAsOneSentence() {
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.members, {}) }) {
            assertEquals(
                "talos-worker-2, worker, 10.20.0.22, Talos (v1.14.7), Warning: nodeReady: kubelet is not healthy",
                description(MembersTags.member("talos-worker-2")),
            )
            assertEquals("talos-worker-1, worker, 10.20.0.21, Talos (v1.14.7), Asking", description(MembersTags.member("talos-worker-1")))
            assertEquals(
                "talos-cp-3, control plane, 10.20.0.13, Talos (v1.14.7), " +
                    "Unknown: The node cannot be reached, or its certificate is not from the cluster CA.",
                description(MembersTags.member("talos-cp-3")),
            )
            assertEquals("talos-cp-1, control plane, 10.20.0.11, Talos (v1.14.7), Ready", description(MembersTags.member("talos-cp-1")))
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

    /** Tab goes from the actions through the header, left to right, into the rows, top to bottom. */
    @Test
    fun tabGoesThroughTheHeaderIntoTheRows() {
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.members, {}) }) {
            onNodeWithTag(MembersTags.REFRESH).performSemanticsAction(SemanticsActions.RequestFocus)
            val order = MemberColumn.entries.map(MembersTags::header) + listOf("talos-cp-1", "talos-cp-2").map(MembersTags::member)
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
        runOnIdle { kotlinx.coroutines.runBlocking { list!!.scrollToItem(12) } }
        runOnIdle { layout = LayoutClass.MEDIUM }
        waitForIdle()
        onNodeWithTag(MembersTags.HEADER).assertExists()
        assertEquals(12, list!!.firstVisibleItemIndex)
        recreation.recreate()
        assertEquals(12, list!!.firstVisibleItemIndex)
        runOnIdle { layout = LayoutClass.COMPACT }
        waitForIdle()
        assertEquals(12, list!!.firstVisibleItemIndex)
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
