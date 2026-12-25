package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.TypedText
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.KeyHost
import io.github.johnnycube.poctos.ui.keys.KeyPane
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.focusedControl
import io.github.johnnycube.poctos.ui.testing.press
import io.github.johnnycube.poctos.ui.testing.walkByTab
import io.github.johnnycube.poctos.ui.write.TYPED_FIELD_TAG
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The member list, a machine, its areas and its writes by keyboard alone, inside the shell's [KeyHost]: what Tab reaches
 * and in which order, where the focus is after a reload and a closed sheet, and what no key may do.
 */
class MachineKeysUiTest {
    private var keys = ScreenKeys()
    private val asked = mutableListOf<MembersIntent>()
    private val writes = mutableListOf<WriteIntent>()

    private fun host(
        size: ScreenshotSize = ScreenshotSize.COMPACT,
        content: @Composable () -> Unit,
        block: DesktopComposeUiTest.() -> Unit,
    ) {
        // New ones for each window, or the focus of the last one would be brought back.
        val own = ScreenKeys().also { keys = it }
        ScreenshotMatrix.render(
            ScreenshotVariant(size, ScreenshotTheme.DARK),
            content = { KeyHost(own) { KeyPane(0) { content() } } },
            block = block,
        )
    }

    private val hosts = MachineSamples.members.rows.map { MembersTags.member(it.member.hostname) }

    private fun DesktopComposeUiTest.tabTo(tag: String) {
        repeat(80) {
            if (focusedControl() == tag) return
            press(Key.Tab)
        }
        assertEquals(tag, focusedControl())
    }

    @Test
    fun theMemberListIsWalkedInReadingOrderAtEveryWidth() {
        val title = listOf(MembersTags.AUTO_REFRESH, MembersTags.REFRESH)
        // Each line of the health that is about one machine opens it.
        val findings = listOf(0, 1).map(NoticeTags::finding)
        val header = { columns: List<MemberColumn> -> columns.map(MembersTags::header) }
        for (size in ScreenshotSize.entries) {
            val order = title + when (size) {
                ScreenshotSize.COMPACT -> listOf(MembersTags.SORT) + findings
                ScreenshotSize.MEDIUM -> findings + header(MembersPresentation.TABLE.columns)
                ScreenshotSize.EXPANDED -> findings + header(MembersPresentation.WIDE_TABLE.columns)
            } + hosts
            host(size, { MembersScreen(MachineSamples.members, asked::add) }) { assertEquals(order, walkByTab(), "$size") }
        }
    }

    /** With the focus nowhere in the list its arrows are not offered; Ctrl+R asks again from anywhere on the screen. */
    @Test
    fun theMemberListsKeys() = host(content = { MembersScreen(MachineSamples.members, asked::add) }) {
        assertEquals(listOf(AppKey.REFRESH), keys.available)
        press(Key.R, ctrl = true)
        assertEquals(listOf<MembersIntent>(MembersIntent.Refresh), asked)
        press(Key.Tab)
        assertEquals(listOf(AppKey.REFRESH, AppKey.PREVIOUS_MACHINE, AppKey.NEXT_MACHINE), keys.available)
    }

    /** The arrow keys go from row to row past a failure's "Show all", where only Tab stops. */
    @Test
    fun theArrowKeysPassShowAll() = host(content = { MembersScreen(MachineSamples.membersLongFailure, asked::add) }) {
        val rows = MachineSamples.membersLongFailure.rows.map { MembersTags.member(it.member.hostname) }
        tabTo(rows.first())
        val down = rows.drop(1).map {
            press(Key.DirectionDown)
            focusedControl()
        }
        assertEquals<List<String?>>(rows.drop(1), down)
        val up = rows.dropLast(1).reversed().map {
            press(Key.DirectionUp)
            focusedControl()
        }
        assertEquals<List<String?>>(rows.dropLast(1).reversed(), up)
        val walked = walkByTab()
        assertTrue(walked.any { it.startsWith("Show all of the ") }, "$walked")
    }

    /** A refresh brings new ones; the row with the focus keeps it, and the arrows go on from it. */
    @Test
    fun aReloadKeepsTheFocusOnItsRow() {
        var state by mutableStateOf(MachineSamples.members)
        host(content = { MembersScreen(state, asked::add) }) {
            tabTo(hosts[1])
            runOnIdle { state = state.copy(refreshing = true) }
            waitForIdle()
            runOnIdle { state = state.copy(refreshing = false, rows = state.rows.reversed()) }
            waitForIdle()
            assertEquals(hosts[1], focusedControl())
            press(Key.DirectionDown)
            assertEquals(hosts[0], focusedControl())
        }
    }

    /** Discovery may list one id twice: Back goes to the machine that was opened, also when a refresh turned the list around. */
    @Test
    fun backFromOneOfTwoMachinesWithOneIdGoesToTheSameMachine() {
        val twins = MachineSamples.members.rows.take(2).map { it.copy(member = it.member.copy(id = "twin")) }
        for (opened in hosts.take(2)) {
            var state by mutableStateOf(MachineSamples.members.copy(rows = twins + MachineSamples.members.rows.drop(2)))
            var screens by mutableStateOf(listOf("members"))
            val machines = mutableListOf<String>()
            val open = { intent: MembersIntent ->
                if (intent is MembersIntent.Open) {
                    machines += MembersTags.member(intent.member.hostname)
                    screens = listOf("members", "machine")
                }
            }
            val own = ScreenKeys()
            ScreenshotMatrix.render(
                ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK),
                content = {
                    KeyHost(own, screens = screens) {
                        if (screens.size == 1) {
                            KeyPane(0, screen = "members") { MembersScreen(state, open) }
                        } else {
                            KeyPane(1, screen = "machine") { Machine(WriteSamples.open) }
                        }
                    }
                },
            ) {
                tabTo(opened)
                press(Key.Enter)
                runOnIdle {
                    state = state.copy(rows = state.rows.reversed())
                    screens = listOf("members")
                }
                waitForIdle()
                assertEquals(opened, focusedControl())
                press(Key.Enter)
                assertEquals(listOf(opened, opened), machines)
            }
        }
    }

    /** A list that fails takes its rows away: the keys still work, and Tab starts again at the top. */
    @Test
    fun aListThatFailsLeavesTheFocusOnTheScreen() {
        var state by mutableStateOf(MachineSamples.members)
        host(content = { MembersScreen(state, asked::add) }) {
            tabTo(hosts[1])
            runOnIdle { state = MembersState(loading = false, failure = TalosFailure.Timeout) }
            waitForIdle()
            press(Key.R, ctrl = true)
            assertEquals(listOf<MembersIntent>(MembersIntent.Refresh), asked)
            assertEquals(listOf(MembersTags.AUTO_REFRESH, MembersTags.REFRESH, "Retry"), walkByTab())
        }
    }

    /** Findings stand worst first: what got worse meanwhile moves the line, and Back still goes to the one that was opened. */
    @Test
    fun backFromAFindingGoesToTheSameFinding() {
        var state by mutableStateOf(MachineSamples.members)
        var screens by mutableStateOf(listOf("members"))
        val own = ScreenKeys()
        fun line() = NoticeTags.finding(state.health!!.findings.indexOfFirst { it.machine == "talos-cp-3" })
        ScreenshotMatrix.render(
            ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK),
            content = {
                KeyHost(own, screens = screens) {
                    if (screens.size == 1) {
                        KeyPane(0, screen = "members") {
                            MembersScreen(state, { if (it is MembersIntent.Open) screens = listOf("members", "machine") })
                        }
                    } else {
                        KeyPane(1, screen = "machine") { Machine(WriteSamples.open) }
                    }
                }
            },
        ) {
            val before = line()
            tabTo(before)
            press(Key.Enter)
            assertEquals(2, screens.size)
            runOnIdle {
                val refused = NodeStatus.Failed(TalosFailure.PermissionDenied("not authorized"))
                state = state.copy(rows = listOf(state.rows.first().copy(status = refused)) + state.rows.drop(1))
                screens = listOf("members")
            }
            waitForIdle()
            assertNotEquals(before, line())
            assertEquals(line(), focusedControl())
        }
    }

    @Test
    fun theSortSheetGivesTheFocusBack() = host(content = { MembersScreen(MachineSamples.members, asked::add) }) {
        tabTo(MembersTags.SORT)
        press(Key.Enter)
        assertEquals(listOf("Close") + MemberColumn.entries.map(MembersTags::sortChoice), walkByTab())
        press(Key.Escape)
        onNodeWithTag(MembersTags.sortChoice(MemberColumn.ROLE)).assertDoesNotExist()
        assertEquals(MembersTags.SORT, focusedControl())
        press(Key.Enter)
        tabTo(MembersTags.sortChoice(MemberColumn.ROLE))
        press(Key.Enter)
        assertEquals(listOf<MembersIntent>(MembersIntent.SortBy(MemberColumn.ROLE)), asked)
        assertEquals(MembersTags.SORT, focusedControl())
    }

    private val worker = WriteSamples.workerState

    @Composable
    private fun Machine(state: MachineWritesState) = MachineScreenWithWrites(worker, {}, state, writes::add)

    @Test
    fun aMachineIsWalkedInReadingOrderAtEveryWidth() {
        val services = (worker.detail!!.services as Outcome.Success).value.size
        for (size in ScreenshotSize.entries) {
            host(size, { Machine(WriteSamples.open) }) {
                val order = walkByTab().filter { it != "Show all" }
                val title = listOf(MachineTags.AUTO_REFRESH, MachineTags.REFRESH)
                val rest = MachineArea.entries.map(MachineTags::area) +
                    MachineTags.KERNEL_LOG + WriteTags.CLOSE_WINDOW + MachineActionKind.entries.map(WriteTags::action)
                // In one column the services come first; beside the rest they are the second column.
                val before = if (machineHasTwoColumns(size.width.dp, fontScale = 1f)) 0 else services
                assertEquals(title, order.take(title.size), "$size")
                val below = order.drop(title.size)
                assertEquals(rest, below.drop(before).take(rest.size), "$size")
                assertEquals(services, (below - rest.toSet()).size, "$size: $order")
            }
        }
    }

    /** The areas hold nothing to press: the list itself is a stop, and the arrow keys and Page down scroll it. */
    @Test
    fun anAreaIsReadByTheArrowKeys() {
        host(content = { AreaScreen(MachineSamples.mounts, {}) }) {
            assertEquals(listOf(AppKey.REFRESH), keys.available)
            press(Key.Tab)
            press(Key.Tab)
            assertEquals(AreaTags.REFRESH, focusedControl())
            press(Key.Tab)
            assertEquals(null, focusedControl())
            press(Key.Tab)
            assertEquals(AreaTags.AUTO_REFRESH, focusedControl())
        }
    }

    /** No key of the app starts a write, opens the window or answers the sheet, wherever the focus is. */
    @Test
    fun noKeyOfTheAppTouchesAWrite() {
        for (state in listOf(WriteSamples.closed, WriteSamples.open, WriteSamples.reboot, WriteSamples.shutdown, WriteSamples.sending)) {
            host(content = { Machine(state) }) {
                var stops = 0
                do {
                    AppKey.entries.filter { it != AppKey.BACK }.forEach { press(it.key, ctrl = it.ctrl) }
                    press(Key.Tab)
                } while (stops++ < 20)
            }
            assertEquals(emptyList(), writes.toList())
        }
    }

    /** The sheet opens with the focus on none of its buttons, so an Enter pressed once more confirms nothing. */
    @Test
    fun theRebootSheetNeedsItsNameTypedAlsoByKeyboard() {
        var state by mutableStateOf(WriteSamples.open)
        val reboot = WriteTags.action(MachineActionKind.REBOOT)
        host(content = { Machine(state) }) {
            tabTo(reboot)
            press(Key.Enter)
            assertEquals(listOf<WriteIntent>(WriteIntent.Start(MachineActionKind.REBOOT)), writes)
            writes.clear()
            runOnIdle { state = WriteSamples.reboot }
            waitForIdle()
            assertEquals(listOf(AppKey.BACK), keys.available)
            press(Key.Enter)
            press(Key.Spacebar)
            assertEquals(emptyList(), writes.toList())
            val order = walkByTab()
            assertEquals(listOf("Close", TYPED_FIELD_TAG, "Keep running"), order, "the button is off while the name is not typed")
            press(Key.Escape)
            assertEquals(listOf<WriteIntent>(WriteIntent.DismissSheet), writes)
            runOnIdle { state = WriteSamples.open }
            waitForIdle()
            // Not on the write it was opened by: one more Enter must not begin it again.
            assertEquals(WriteTags.CLOSE_WINDOW, focusedControl())
        }
    }

    /** With the write still going on the focus goes to the way back to its view, else to the window's button. */
    @Test
    fun afterTheProgressTheFocusIsOnNoWrite() {
        val goingOn = listOf(WriteSamples.sending, WriteSamples.leaving)
        val ended = listOf(WriteSamples.back, WriteSamples.refused, WriteSamples.unknown)
        for (first in goingOn + ended) {
            var state by mutableStateOf(first)
            host(content = { Machine(state) }) {
                press(Key.Escape)
                assertEquals(listOf<WriteIntent>(WriteIntent.DismissProgress), writes)
                writes.clear()
                val left = if (first in goingOn) first.progress!!.copy(hidden = true) else null
                runOnIdle { state = first.copy(progress = left) }
                waitForIdle()
                assertEquals(if (left != null) WriteTags.SHOW_PROGRESS else WriteTags.CLOSE_WINDOW, focusedControl())
                if (left != null) {
                    press(Key.Enter)
                    assertEquals(listOf<WriteIntent>(WriteIntent.ShowProgress), writes)
                    writes.clear()
                }
            }
        }
    }

    /** A window that closed under the progress leaves its other button there. */
    @Test
    fun afterTheProgressOfAClosedWindowTheFocusIsOnItsButton() {
        var state by mutableStateOf(WriteSamples.notSent)
        host(content = { Machine(state) }) {
            press(Key.Escape)
            runOnIdle { state = WriteSamples.closed }
            waitForIdle()
            assertEquals(WriteTags.OPEN_WINDOW, focusedControl())
        }
    }

    /** The Enter on the button turns the sheet into the progress, and closes nothing there. */
    @Test
    fun theEnterThatConfirmsDoesNotCloseTheProgress() {
        var state by mutableStateOf(WriteSamples.rebootTyped)
        host(content = {
            MachineScreenWithWrites(worker, {}, state, {
                writes += it
                if (it is WriteIntent.Confirm) state = WriteSamples.back
            })
        }) {
            repeat(4) { press(Key.Tab) }
            press(Key.Enter)
            waitForIdle()
            assertTrue(writes.single() is WriteIntent.Confirm)
            press(Key.Tab)
            assertEquals("Close", focusedControl())
            assertEquals(1, writes.size, "$writes")
        }
    }

    /** Typing is the field's, the characters of the app's keys too; Enter in the field confirms nothing. */
    @Test
    fun theSheetOfARebootTakesTypingOnly() = takesTypingOnly(WriteSamples.reboot)

    @Test
    fun theSheetOfAShutdownTakesTypingOnly() = takesTypingOnly(WriteSamples.shutdown)

    private fun takesTypingOnly(sample: MachineWritesState) {
        // A text of its own: the samples are shared.
        val typed = TypedText()
        val sheet = sample.copy(sheet = sample.sheet!!.copy(typed = typed))
        val shown = (sheet.sheet!!.plan as WritePlan.Ready).shown
        host(content = { Machine(sheet) }) {
            press(Key.Tab)
            press(Key.Tab)
            assertEquals(TYPED_FIELD_TAG, focusedControl())
            onNodeWithTag(TYPED_FIELD_TAG).performTextInput(worker.route.hostname)
            press(Key.Enter)
            assertEquals(emptyList<WriteIntent>(), writes)
            assertEquals(worker.route.hostname, typed.of(shown))
            val order = walkByTab()
            assertTrue(order.containsAll(listOf("Close", TYPED_FIELD_TAG, "Keep running")), "$order")
            press(Key.Escape)
            assertEquals(listOf<WriteIntent>(WriteIntent.DismissSheet), writes)
        }
    }

    /** The button of the write window goes when the window opens, and the writes are disabled when it closes by itself. */
    @Test
    fun theWindowsButtonsHandTheFocusToEachOther() {
        var state by mutableStateOf(WriteSamples.closed)
        host(content = { Machine(state) }) {
            tabTo(WriteTags.OPEN_WINDOW)
            runOnIdle { state = WriteSamples.closed.copy(requestingWindow = true) }
            waitForIdle()
            press(Key.Enter)
            assertEquals(emptyList(), writes.toList())
            assertEquals(WriteTags.OPEN_WINDOW, focusedControl())
            runOnIdle { state = WriteSamples.open }
            waitForIdle()
            assertEquals(WriteTags.CLOSE_WINDOW, focusedControl())
            press(Key.Tab)
            assertEquals(WriteTags.action(MachineActionKind.REBOOT), focusedControl())
            runOnIdle { state = WriteSamples.closed }
            waitForIdle()
            assertEquals(WriteTags.OPEN_WINDOW, focusedControl())
        }
    }

    /** The two panes of a tablet: the focused one refreshes. */
    @Test
    fun ctrlRRefreshesThePaneWithTheFocus() {
        val machine = mutableListOf<MachineIntent>()
        ScreenshotMatrix.render(ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK), content = {
            KeyHost(keys) {
                Row {
                    KeyPane(0, Modifier.weight(0.4f)) { MembersScreen(MachineSamples.membersSelected, asked::add) }
                    KeyPane(1, Modifier.weight(0.6f)) { MachineScreen(worker, machine::add) }
                }
            }
        }) {
            tabTo(MachineTags.REFRESH)
            press(Key.R, ctrl = true)
            assertEquals(listOf<MachineIntent>(MachineIntent.Refresh), machine)
            assertTrue(asked.isEmpty())
            tabTo(MembersTags.REFRESH)
            press(Key.R, ctrl = true)
            assertEquals(listOf<MembersIntent>(MembersIntent.Refresh), asked)
            assertEquals(1, machine.size)
        }
        assertFalse(keys.covered)
    }
}
