package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.usecase.write.EtcdRisk
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.FollowStep
import io.github.johnnycube.poctos.domain.usecase.write.WindowRequest
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_lapsed
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_server_changed
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.spoken.ANNOUNCEMENT_TAG
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.assertWholeContaining
import io.github.johnnycube.poctos.ui.text.UntrustedTextCut
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.theme.ThemeVariant
import io.github.johnnycube.poctos.ui.time.LocalClock
import io.github.johnnycube.poctos.ui.write.TYPED_FIELD_TAG
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The Actions of a machine: writes are disabled outside the window, open inside it, and an unknown outcome has no retry. */
@OptIn(ExperimentalTestApi::class)
class MachineWritesUiTest {
    private val intents = mutableListOf<WriteIntent>()

    @Test
    fun outsideTheWindowTheWritesAreDisabledAndTheWindowCanBeOpened() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(WriteSamples.closed, { intents += it }) } }
        MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertIsNotEnabled() }
        onNodeWithTag(WriteTags.OPEN_WINDOW).assertIsEnabled().performClick()
        assertEquals(listOf<WriteIntent>(WriteIntent.OpenWindow), intents)
    }

    @Test
    fun insideTheWindowEachWriteOpensItsSheetAndTheWindowCanBeClosed() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(WriteSamples.open, { intents += it }) } }
        onNodeWithTag(WriteTags.action(MachineActionKind.SHUTDOWN)).assertIsEnabled().performClick()
        onNodeWithTag(WriteTags.CLOSE_WINDOW).performClick()
        assertEquals(listOf(WriteIntent.Start(MachineActionKind.SHUTDOWN), WriteIntent.CloseWindow), intents)
    }

    @Test
    fun aReaderSeesWhyItCannotWrite() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(WriteSamples.reader, { intents += it }) } }
        MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertDoesNotExist() }
        onNodeWithTag(WriteTags.OPEN_WINDOW).assertDoesNotExist()
        onNodeWithText("os:reader", substring = true).assertExists()
    }

    /** A write is confirmed by the machine's name, so one without a name gets neither, and its sheet says why. */
    @Test
    fun aMachineWithoutANameCannotBeRebootedOrShutDown() = runDesktopComposeUiTest(width = 400, height = 900) {
        fun nameless(kind: MachineActionKind): MachineWritesState {
            val route = WriteSamples.open.route
            return WriteSamples.open.copy(sheet = WriteSheet(kind, WritePlan.OtherMachine(route.node, route.hostname, "")))
        }
        var state by mutableStateOf(nameless(MachineActionKind.REBOOT))
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineWriteOverlay(state, { intents += it }, OverlayPlacement.BOTTOM_SHEET) } }
        for (kind in MachineActionKind.entries) {
            runOnIdle { state = nameless(kind) }
            onNodeWithText("has no hostname, so it cannot be confirmed by name", substring = true).assertExists()
            onNodeWithTag(TYPED_FIELD_TAG).assertDoesNotExist()
        }
    }

    /** Said near the consequence and in the progress; the name is typed all the same. */
    @Test
    fun theDemoSaysThatNoMachineIsTouchedAndStillAsksForTheName() = runDesktopComposeUiTest(width = 400, height = 900) {
        val words = "This is the demo. No machine is touched."
        var state by mutableStateOf(WriteSamples.demoReboot)
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineWriteOverlay(state, { intents += it }, OverlayPlacement.BOTTOM_SHEET) } }
        onNodeWithText(words).assertExists()
        onNodeWithTag(TYPED_FIELD_TAG).assertExists()
        runOnIdle { state = WriteSamples.demoLeaving }
        onNodeWithText(words).assertExists()
        for (real in listOf(WriteSamples.reboot, WriteSamples.leaving)) {
            runOnIdle { state = real }
            onNodeWithText(words).assertDoesNotExist()
        }
    }

    /** A real machine stays off until someone powers it on; in the demo nobody can, so neither view says that it takes someone. */
    @Test
    fun aShutdownInTheDemoSaysThatTheMachineComesBack() = runDesktopComposeUiTest(width = 400, height = 900) {
        val words = "This is the demo. No machine is touched. A demo machine starts again by itself after three minutes."
        var state by mutableStateOf(WriteSamples.demoShutdown)
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineWriteOverlay(state, { intents += it }, OverlayPlacement.BOTTOM_SHEET) } }
        onNodeWithText(words).assertExists()
        onNodeWithText("Shut down demo-worker-1 (192.0.2.21) of demo. Its pods stop and it powers off.").assertExists()
        onNodeWithText("powers it on", substring = true).assertDoesNotExist()
        runOnIdle { state = WriteSamples.demoOff }
        onNodeWithText(words).assertExists()
        onNodeWithText("No answer from demo-worker-1 for 30 seconds, so it is probably off.").assertExists()
        onNodeWithText("Power it on", substring = true).assertDoesNotExist()
        runOnIdle { state = WriteSamples.shutdown }
        onNodeWithText("starts again by itself", substring = true).assertDoesNotExist()
        onNodeWithText(
            "It stays off until someone powers it on, at the machine, its BMC or its hypervisor.",
            substring = true,
        ).assertExists()
        runOnIdle { state = WriteSamples.off }
        onNodeWithText("Power it on to bring it back.", substring = true).assertExists()
    }

    @Test
    fun whileAWriteIsFollowedNoOtherStarts() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(WriteSamples.leaving, { intents += it }) } }
        MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertIsNotEnabled() }
    }

    @Test
    fun aFollowedWriteIsCalledUnderWayAndARefusedOneIsNot() = runDesktopComposeUiTest(width = 400, height = 900) {
        var state by mutableStateOf(WriteSamples.leaving)
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(state, { intents += it }) } }
        onAllNodesWithText("A write to this machine is under way.").assertCountEquals(1)
        state = WriteSamples.refused
        waitForIdle()
        onAllNodesWithText("A write to this machine is under way.").assertCountEquals(0)
        MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertIsNotEnabled() }
    }

    /** The view of a write that goes on was closed. The Actions say why they are off and open it again. */
    @Test
    fun aWriteBehindItsClosedViewKeepsTheActionsOffAndCanBeOpened() = runDesktopComposeUiTest(width = 400, height = 900) {
        var state by mutableStateOf(WriteSamples.sendingHidden)
        setContent {
            PoctosTheme(ThemeVariant.DARK) { MachineScreenWithWrites(WriteSamples.workerState, {}, state, { intents += it }) }
        }
        val words = mapOf(
            WriteSamples.sendingHidden to "A reboot of this machine is under way. No other write until",
            WriteSamples.leavingHidden to "A reboot was sent to this machine. No other write until poctos has seen the machine back.",
        )
        for ((hidden, text) in words) {
            state = hidden
            waitForIdle()
            onNodeWithTag(WriteTags.PROGRESS).assertDoesNotExist()
            MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertIsNotEnabled() }
            onNodeWithText(text, substring = true).assertExists()
        }
        onNodeWithTag(WriteTags.SHOW_PROGRESS).performScrollTo().performClick()
        assertEquals(listOf<WriteIntent>(WriteIntent.ShowProgress), intents)
        for (ended in listOf(WriteSamples.backHidden, WriteSamples.lateHidden)) {
            state = ended
            waitForIdle()
            MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertIsEnabled() }
            onNodeWithText("Show progress says what poctos saw of the last reboot.").assertExists()
            onNodeWithTag(WriteTags.SHOW_PROGRESS).assertExists()
        }
    }

    /** Another screen, another registration or an earlier run of the app sent it. The Actions are off and say which. */
    @Test
    fun aWriteSentElsewhereKeepsTheActionsOffAndIsNamed() = runDesktopComposeUiTest(width = 400, height = 900) {
        var state by mutableStateOf(WriteSamples.sentElsewhere)
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(state, { intents += it }) } }
        MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertIsNotEnabled() }
        onNodeWithText("A reboot of this machine is under way. No other write until", substring = true).assertExists()
        onNodeWithTag(WriteTags.SHOW_PROGRESS).assertDoesNotExist()
        state = WriteSamples.acceptedElsewhere
        waitForIdle()
        MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertIsNotEnabled() }
        onNodeWithText("A reboot was sent to this machine. No other write until poctos has seen the machine back.").assertExists()
        onNodeWithText("Sent just now. This lasts 10 minutes at most.").assertExists()
        onNodeWithTag(WriteTags.SHOW_PROGRESS).performClick()
        assertEquals(listOf<WriteIntent>(WriteIntent.ShowProgress), intents)
    }

    private fun SemanticsNode.words(): String = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        ?: config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()

    /** Said when it opens, once, and not while the prompt that opened it is still in front; not again with every second that is drawn. */
    @Test
    fun theWindowsTimeIsSaidOnceAtTheOpening() = runDesktopComposeUiTest(width = 400, height = 900) {
        mainClock.autoAdvance = false
        var state by mutableStateOf(WriteSamples.closed)
        var inFront by mutableStateOf(true)
        val window = object : WindowInfo {
            override val isWindowFocused: Boolean get() = inFront
        }
        setContent {
            CompositionLocalProvider(LocalWindowInfo provides window) {
                PoctosTheme(ThemeVariant.DARK) { MachineActions(state, { intents += it }) }
            }
        }
        fun said() = onAllNodesWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNodes().map { it.words() }
        mainClock.advanceTimeBy(500)
        inFront = false
        state = WriteSamples.open
        mainClock.advanceTimeBy(2_000)
        assertEquals(emptyList(), said(), "behind the prompt")
        inFront = true
        mainClock.advanceTimeBy(500)
        assertEquals(emptyList(), said(), "the screen reader drops what comes with the window")
        mainClock.advanceTimeBy(1_000)
        assertEquals(listOf("Write window open, 9 minutes 12 seconds left."), said())
        repeat(6) { second ->
            state = state.copy(access = state.access!!.copy(windowLeft = 9.minutes + (11 - second).seconds))
            mainClock.advanceTimeBy(1_000)
        }
        assertEquals(emptyList(), said())
    }

    /** Closed while its sentence is still there: the next opening says its own, at its own time, also the same once more. */
    @Test
    fun aWindowOpenedAgainSaysNothingOfTheOneBefore() = runDesktopComposeUiTest(width = 400, height = 900) {
        mainClock.autoAdvance = false
        var state by mutableStateOf(WriteSamples.closed)
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(state, { intents += it }) } }
        fun said() = onAllNodesWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNodes().map { it.words() }
        mainClock.advanceTimeBy(500)
        repeat(3) { round ->
            // The first two leave the same time, the third another one.
            val left = if (round == 2) 8.minutes else 9.minutes
            state = WriteSamples.open.copy(access = WriteSamples.open.access!!.copy(windowLeft = left))
            mainClock.advanceTimeBy(500)
            assertEquals(emptyList(), said(), "opening $round, at once")
            mainClock.advanceTimeBy(1_000)
            assertEquals(listOf("Write window open, ${left.inWholeMinutes} minutes left."), said(), "opening $round")
            state = WriteSamples.closed
            mainClock.advanceTimeBy(500)
            assertEquals(emptyList(), said(), "closed $round")
        }
    }

    /** In the Actions and in the sheet that asks for the acknowledgement; without it when the phone's clock is behind the write. */
    @Test
    fun theLastWriteSaysHowLongAgoItWas() = runDesktopComposeUiTest(width = 400, height = 900) {
        val at = WriteSamples.lastUnknown.lastWrite!!.at
        var now by mutableStateOf(at + 3.minutes)
        var state by mutableStateOf(WriteSamples.lastAccepted)
        setContent {
            val clock = remember(now) {
                object : Clock {
                    override fun now(): Instant = now
                }
            }
            CompositionLocalProvider(LocalClock provides clock) {
                PoctosTheme(ThemeVariant.DARK) {
                    MachineActions(state, {})
                    MachineWriteOverlay(state, {}, OverlayPlacement.BOTTOM_SHEET)
                }
            }
        }
        onNodeWithText("Last write to this machine: reboot 3 min ago, accepted.").assertExists()
        onNodeWithContentDescription("Last write to this machine: reboot 3 minutes ago, accepted.").assertExists()
        now = at + 41.days
        state = WriteSamples.afterUnknown
        waitForIdle()
        onNodeWithText(
            "Last write to this machine: reboot 41 days ago, outcome unknown. Check the machine before you send another.",
        ).assertExists()
        onNodeWithText(
            "poctos does not know whether the last reboot, 41 days ago, reached talos-worker-2. Check the machine before you send another.",
        ).assertExists()
        now = at - 1.days
        waitForIdle()
        onNodeWithText("Last write to this machine: reboot, outcome unknown. Check the machine before you send another.").assertExists()
        onNodeWithText(
            "poctos does not know whether the last reboot reached talos-worker-2. Check the machine before you send another.",
        ).assertExists()
    }

    /** The risk in words where one more failure stops etcd; the numbers alone where it does not. */
    @Test
    fun theSheetOfAControlPlaneNodeSaysWhatMayNotFail() = runDesktopComposeUiTest(width = 400, height = 900) {
        var state by mutableStateOf(WriteSamples.controlPlaneReboot)
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineWriteOverlay(state, {}, OverlayPlacement.BOTTOM_SHEET) } }
        onNodeWithText(
            "While this node is away, no other control plane node may fail, or etcd and the Kubernetes API stop. " +
                "etcd keeps 2 of 3 voting members and needs 2.",
        ).assertExists()
        val plan = state.sheet!!.plan as WritePlan.Ready
        state = state.copy(sheet = state.sheet!!.copy(plan = plan.copy(etcd = EtcdRisk.Remaining(voting = 5, remaining = 4))))
        waitForIdle()
        onNodeWithText("etcd keeps 4 of 5 voting members and needs 3.").assertExists()
    }

    /** The title names the action and the line under it the machine and the cluster; the sentences say what was refused or not sent. */
    @Test
    fun theProgressSaysWhatWasSentAndWhere() = runDesktopComposeUiTest(width = 400, height = 900) {
        var state by mutableStateOf(WriteSamples.off)
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineWriteOverlay(state, {}, OverlayPlacement.BOTTOM_SHEET) } }
        onNodeWithText("Shutdown").assertExists()
        onNodeWithText("talos-worker-2 · homelab").assertExists()
        onNodeWithText("Shutdown of talos-worker-2 started.").assertExists()
        state = WriteSamples.refused
        waitForIdle()
        onNodeWithText("Reboot").assertExists()
        onNodeWithText("talos-worker-2 refused the reboot. Nothing happened.").assertExists()
        state = WriteSamples.notSent
        waitForIdle()
        onNodeWithText("The reboot was not sent: the write window closed.").assertExists()
    }

    /** A machine that went down by an accepted write is meant to be silent; after anything less certain it is out of reach. */
    @Test
    fun aMachineThatRestartsIsNotCalledOutOfReach() = runDesktopComposeUiTest(width = 400, height = 900) {
        val away = WriteSamples.outOfReach
        fun with(change: (FollowState) -> FollowState) = away.copy(progress = away.progress!!.let { it.copy(follow = change(it.follow!!)) })
        var state by mutableStateOf(away)
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineWriteOverlay(state, {}, OverlayPlacement.BOTTOM_SHEET) } }
        onNodeWithText("No answer, as expected while it restarts").assertExists()
        state = with { it.copy(action = MachineActionKind.SHUTDOWN) }
        waitForIdle()
        onNodeWithText("No answer. poctos checks whether it stays off.").assertExists()
        for (unsure in listOf(
            with {
                it.copy(late = true)
            },
            with { it.copy(failure = TalosFailure.Unauthenticated) },
            WriteSamples.unknown,
        )) {
            state = unsure
            waitForIdle()
            onNodeWithText("Out of reach").assertExists()
            onNodeWithText("No answer", substring = true).assertDoesNotExist()
        }
    }

    /** A hostname of 253 characters at twice the font size: the sentence folds, and the rest of it is one press away. */
    @Test
    fun aSentenceOfTheProgressIsNeverCutWithoutAWayToTheRest() {
        val host = List(4) { "a".repeat(60) }.joinToString(".")
        val progress = WriteSamples.leaving.progress!!
        val follow = progress.follow!!.copy(step = FollowStep.SETTLING, late = true)
        val late = WriteSamples.leaving.copy(progress = progress.copy(follow = follow))
        for (state in listOf(
            WriteSamples.sending,
            WriteSamples.leaving,
            WriteSamples.refused,
            WriteSamples.unknown,
            WriteSamples.noRestartSeen,
            late,
        )) {
            val long = state.copy(route = state.route.copy(hostname = host))
            ScreenshotMatrix.render(
                ScreenshotVariant(
                    ScreenshotSize.COMPACT,
                    ScreenshotTheme.DARK,
                ),
                width = 320,
                fontScale = 2f,
                content = {
                    MachineWriteOverlay(long, {}, OverlayPlacement.BOTTOM_SHEET)
                },
            ) {
                val cut = onAllNodes(
                    SemanticsMatcher.expectValue(UntrustedTextCut, true),
                    useUnmergedTree = true,
                ).fetchSemanticsNodes().size
                val buttons = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)).fetchSemanticsNodes()
                val more = buttons.size
                assertTrue(cut > 0 || state == WriteSamples.noRestartSeen, "nothing is long here")
                assertEquals(cut, more, "texts cut, and buttons that show the rest")
                val names = buttons.map { it.config[SemanticsProperties.ContentDescription].joinToString() }
                assertEquals(names.distinct(), names, "each says what it belongs to")
                if (state == late) assertEquals(4, more, "the machine, the answer, the step and the delay")
            }
        }
    }

    /** Each sentence of the progress is said by itself, so a step does not bring the first sentence again. */
    @Test
    fun aStepOfTheProgressIsSaidAlone() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineWriteOverlay(WriteSamples.leaving, {}, OverlayPlacement.BOTTOM_SHEET) } }
        val live = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).fetchSemanticsNodes()
        assertEquals(listOf("Reboot of", "Going down:"), live.map { it.words().split(" ").take(2).joinToString(" ") })
    }

    /** The end of a follow without the confirmed name is one sentence of its own, as the other steps are, and says nothing twice. */
    @Test
    fun theUnconfirmedEndIsSaidAlone() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineWriteOverlay(WriteSamples.unconfirmed, {}, OverlayPlacement.BOTTOM_SHEET) } }
        val live = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).fetchSemanticsNodes().map { it.words() }
        assertEquals(2, live.size, "$live")
        assertTrue(live.first().startsWith("Reboot of"))
        assertTrue("may not be back. The machine at this address gives another name, or none. poctos has stopped checking." in live.last())
    }

    /** A screen reader hears of the hold once, not each minute; the minutes can still be read. */
    @Test
    fun theHoldIsAnnouncedOnceWithoutItsMinutes() = runDesktopComposeUiTest(width = 400, height = 900) {
        var state by mutableStateOf(WriteSamples.acceptedElsewhere)
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(state, { intents += it }) } }
        val live = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
        fun spoken() = onAllNodes(live).fetchSemanticsNodes().map { it.id to it.config.getOrNull(SemanticsProperties.Text)?.joinToString() }
        val first = spoken()
        assertEquals(
            listOf("A reboot was sent to this machine. No other write until poctos has seen the machine back."),
            first.map {
                it.second
            },
        )
        state = WriteSamples.leavingHidden
        waitForIdle()
        onNodeWithText("Sent 3 min ago. This lasts 7 min more at most.").assertExists()
        onNodeWithContentDescription("Sent 3 minutes ago. This lasts 7 minutes more at most.").assertExists()
        assertEquals(first, spoken(), "the same node with the same words: nothing to announce")
    }

    /** No way to this screen's older view beside the words about another write. */
    @Test
    fun theViewOfAnEarlierWriteIsNotOfferedForAnotherOnesHold() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(WriteSamples.sentElsewhereAfterOwn, { intents += it }) } }
        onNodeWithText("A reboot of this machine is under way. No other write until", substring = true).assertExists()
        onNodeWithTag(WriteTags.SHOW_PROGRESS).assertDoesNotExist()
    }

    /** Until the log said whether a write holds the machine, the actions are off. */
    @Test
    fun theActionsAreOffUntilTheHoldIsRead() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineActions(WriteSamples.open.copy(checkingHold = true), { intents += it }) } }
        MachineActionKind.entries.forEach { onNodeWithTag(WriteTags.action(it)).assertIsNotEnabled() }
    }

    @Test
    fun anUnknownOutcomeOffersNoRetry() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent {
            PoctosTheme(ThemeVariant.DARK) {
                MachineActions(WriteSamples.lastUnknown, { intents += it })
                MachineWriteOverlay(WriteSamples.unknown, { intents += it }, OverlayPlacement.forPalette(LayoutClass.COMPACT))
            }
        }
        // The words ask to check before trying again; no button offers to.
        for (words in listOf("Retry", "Try again", "Send again", "Reboot talos")) {
            onNode(hasClickAction() and hasText(words, substring = true, ignoreCase = true)).assertDoesNotExist()
        }
        onNodeWithText("Outcome unknown").assertExists()
    }

    /**
     * A write the channel did not send because the cluster's endpoints or CA changed says so in
     * a sentence of its own, not inside "The reboot was not sent: …"; every other reason keeps that frame.
     */
    @Test
    fun aServerThatChangedHasASentenceOfItsOwn() = runDesktopComposeUiTest(width = 400, height = 900) {
        val state = WriteSamples.serverChanged
        val machine = WriteSamples.workerState.copy(route = state.route)
        setContent { PoctosTheme(ThemeVariant.DARK) { MachineScreenWithWrites(machine, {}, state, {}) } }
        onNodeWithText(SERVER_CHANGED_TEXT).assertExists()
        onNodeWithText("was not sent:", substring = true).assertDoesNotExist()
        val wording = notSentWording(NotSentReason.SERVER_CHANGED)
        assertEquals(NotSentWording(Res.string.write_not_sent_server_changed, wrapped = false), wording)
        assertTrue(NotSentReason.entries.filter { it != NotSentReason.SERVER_CHANGED }.all { notSentWording(it).wrapped })
    }

    /**
     * A confirmation that lapsed after the channel took it says what may have happened and that nothing was sent, in the
     * same sentence as pock8s's; a refused ticket keeps its own words.
     */
    @Test
    fun aLapsedConfirmationSaysSoAndARefusedTicketKeepsItsWords() = runDesktopComposeUiTest(width = 400, height = 900) {
        var state by mutableStateOf(WriteSamples.lapsed)
        setContent {
            PoctosTheme(ThemeVariant.DARK) {
                MachineScreenWithWrites(WriteSamples.workerState.copy(route = state.route), {}, state, {})
            }
        }
        onNodeWithText(LAPSED_TEXT).assertExists()
        assertEquals(NotSentWording(Res.string.write_not_sent_lapsed, wrapped = true), notSentWording(NotSentReason.LAPSED))
        state = WriteSamples.ticketRefused
        waitForIdle()
        onNodeWithText(LAPSED_TEXT).assertDoesNotExist()
        onNodeWithText("The reboot was not sent: the confirmation was not accepted.").assertExists()
    }

    /**
     * The names of a server's certificate reach these lines. They are drawn as untrusted text, a direction
     * override as its code point, and whole at twice the font size on a small phone.
     */
    @Test
    fun aFailedWindowRequestShowsTheCertificatesNamesAsUntrustedText() = ScreenshotMatrix.render(
        phone,
        height = 900,
        width = 320,
        fontScale = 2f,
        content = { MachineActions(WriteSamples.closed.copy(windowNotice = WindowRequest.Failed(mismatch)), {}) },
    ) {
        assertWholeContaining(SHOWN_NAMES)
        onNodeWithText("\u202E", substring = true).assertDoesNotExist()
    }

    @Test
    fun aFailedPollWhileFollowingShowsTheCertificatesNamesAsUntrustedText() = ScreenshotMatrix.render(
        phone,
        height = 900,
        width = 320,
        fontScale = 2f,
        content = {
            val progress = WriteSamples.leaving.progress!!
            val state = WriteSamples.leaving.copy(progress = progress.copy(follow = progress.follow!!.copy(failure = mismatch)))
            MachineWriteOverlay(state, {}, OverlayPlacement.forPalette(LayoutClass.COMPACT))
        },
    ) {
        assertWholeContaining(SHOWN_NAMES)
        onNodeWithText("\u202E", substring = true).assertDoesNotExist()
    }

    private val phone = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.LIGHT)
    private val mismatch = TalosFailure.ServerNameMismatch("talos.lan", listOf("talos-\u202Erekrow", "10.20.0.11"), everyEndpoint = true)

    private companion object {
        const val SHOWN_NAMES = "The certificate names talos-‹U+202E›rekrow, 10.20.0.11."
        const val LAPSED_TEXT =
            "The reboot was not sent: the app locked or went to the background, the write window closed, or the confirmation ran out " +
                "before it went out."
        const val SERVER_CHANGED_TEXT =
            "The write would have gone to another server than the one you confirmed. Open the cluster and confirm again."
    }
}
