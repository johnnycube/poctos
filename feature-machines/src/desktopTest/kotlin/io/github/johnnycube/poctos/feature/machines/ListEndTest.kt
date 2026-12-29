package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.NetworkDetail
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.assertRoomForTheTaskbar
import io.github.johnnycube.poctos.ui.testing.endOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The last entry of each screen of machines scrolls clear of the taskbar that floats over a tablet's window. */
class ListEndTest {
    private val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK)

    @Test
    fun theLastMachineScrollsClearOfAFloatingTaskbar() {
        val many = MachineSamples.members.copy(rows = MachineSamples.manyRows)
        assertRoomForTheTaskbar(hasTestTag(MembersTags.LIST), least = 16.dp) { MembersScreen(many, {}) }
    }

    /** The empty state stands in the middle of the list. With room below it, it would scroll without need. */
    @Test
    fun aListWithoutMachinesHasNothingToScroll() =
        ScreenshotMatrix.render(expanded, content = { MembersScreen(MachineSamples.membersEmpty, {}) }) {
            onNodeWithTag(MembersTags.EMPTY).assertIsDisplayed()
            val scroll = onNodeWithTag(MembersTags.LIST).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            assertEquals(0f, scroll.maxValue())
        }

    /** Notices without a machine, as of an expired certificate: they scroll as the rows do, and need the same room. */
    @Test
    fun theEndOfAListWithNoticesAloneScrollsClearOfAFloatingTaskbar() {
        val notices = MachineSamples.membersEmpty.copy(certificates = MachineSamples.membersDeniedWithNotices.certificates)
        assertRoomForTheTaskbar(hasTestTag(MembersTags.LIST), least = 16.dp) { Box { MembersScreen(notices, {}, Modifier.height(250.dp)) } }
    }

    /** The sheet of a reboot covers its machine alone, and its keyboard the list beside it too. */
    @Test
    fun theMachinesBesideASheetEndAboveItsKeyboard() {
        val many = MachineSamples.members.copy(rows = MachineSamples.manyRows)
        val list: @Composable () -> Unit = { FakeInsets(keyboard = 400) { Box { MembersScreen(many, {}, Modifier.width(450.dp)) } } }
        ScreenshotMatrix.render(expanded, content = { list() }) {
            val end = endOf(hasTestTag(MembersTags.LIST))
            assertEquals(400.dp, end.list, "the list stands on the keyboard")
            assertTrue(end.row <= 400.dp, "the last machine ends at ${end.row}")
        }
    }

    /**
     * The machine beside its log has no field of its own there, but the keyboard that the log's filter opens covers both. In one
     * column and in two, the actions can be scrolled above it.
     */
    @Test
    fun aMachineBesideItsLogEndsAboveTheKeyboardOfTheFilter() {
        for (width in listOf(500.dp, 740.dp)) {
            val machine: @Composable () -> Unit = {
                FakeInsets(keyboard = 400) {
                    Box { MachineScreenWithWrites(MachineSamples.controlPlane, {}, WriteSamples.closed, {}, Modifier.width(width)) }
                }
            }
            ScreenshotMatrix.render(expanded, content = { machine() }) {
                val column = hasScrollAction() and hasAnyDescendant(hasTestTag(WriteTags.action(MachineActionKind.SHUTDOWN)))
                assertEquals(400.dp, endOf(column).list, "$width wide, the column stands on the keyboard")
                for (kind in listOf(MachineActionKind.REBOOT, MachineActionKind.SHUTDOWN)) {
                    val action = onNodeWithTag(WriteTags.action(kind)).performScrollTo().assertIsDisplayed()
                    val end = action.getUnclippedBoundsInRoot().bottom
                    assertTrue(end <= 400.dp, "$width wide, $kind ends at $end")
                }
            }
        }
    }

    /** As narrow in every window, so that it ends with the same section. */
    @Test
    fun theEndOfAMachineScrollsClearOfAFloatingTaskbar() =
        assertRoomForTheTaskbar(hasScrollAction() and hasAnyDescendant(hasTestTag(MachineTags.AREAS)), least = 24.dp) {
            Box { MachineScreen(MachineSamples.controlPlane, {}, Modifier.width(360.dp)) }
        }

    @Test
    fun theLastItemOfAnAreaScrollsClearOfAFloatingTaskbar() {
        val link = Fixtures.links().first()
        val links = NetworkDetail(Outcome.Success((1..40).map { link.copy(id = "veth$it") }), Outcome.Success(emptyList()))
        val network = MachineSamples.network.copy(content = AreaContent.Network.of(links))
        assertRoomForTheTaskbar(hasTestTag(AreaTags.LIST), least = 24.dp) {
            Box { AreaScreen(network, {}, Modifier.width(360.dp)) }
        }
    }
}
