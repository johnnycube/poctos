package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.time.LocalClock
import io.github.johnnycube.poctos.ui.write.TYPED_FIELD_TAG
import kotlin.test.Test

/**
 * The writes of a machine (spec, "Writes"): its Actions, the sheets over the machine screen in the overlay of each size
 * class, and the progress after a write, also at twice the font size on a phone.
 */
class WritesScreenshotTest {
    private val phone = listOf(ScreenshotSize.COMPACT)

    private fun actions(name: String, state: MachineWritesState, height: Int = 420) = ScreenshotMatrix.capture(
        name,
        phone,
        height = height,
    ) {
        AtSampleTime { Column(Modifier.padding(16.dp)) { MachineActions(state, {}) } }
    }

    /** The pictures name how long ago a write was. */
    @Composable
    private fun AtSampleTime(content: @Composable () -> Unit) = CompositionLocalProvider(LocalClock provides WriteSamples.clock, content)

    private fun over(
        name: String,
        state: MachineWritesState,
        sizes: List<ScreenshotSize> = ScreenshotSize.entries,
        machine: MachineState = WriteSamples.workerState,
    ) =
        ScreenshotMatrix.capture(name, sizes) {
            AtSampleTime { MachineScreenWithWrites(machine.copy(route = state.route), {}, state, {}) }
        }

    private fun largeFont(name: String, state: MachineWritesState, height: Int = 1400) =
        ScreenshotMatrix.capture(name, phone, height = height, width = 360, fontScale = 2f) {
            AtSampleTime { MachineScreenWithWrites(WriteSamples.workerState.copy(route = state.route), {}, state, {}) }
        }

    @Test
    fun actionsWindowClosed() = actions("write-actions-closed", WriteSamples.closed)

    @Test
    fun actionsWindowOpen() = actions("write-actions-open", WriteSamples.open)

    @Test
    fun actionsReader() = actions("write-actions-reader", WriteSamples.reader, height = 240)

    @Test
    fun actionsPromptFailed() = actions("write-actions-prompt-failed", WriteSamples.promptFailed)

    /** The last write's outcome is unknown: the glyph and the words, and no retry anywhere. */
    @Test
    fun actionsLastUnknown() = actions("write-actions-last-unknown", WriteSamples.lastUnknown)

    @Test
    fun actionsLastAccepted() = actions("write-actions-last-accepted", WriteSamples.lastAccepted)

    /** A write goes on behind its closed view, and one that ended there. */
    @Test
    fun actionsProgressHidden() = actions("write-actions-progress-hidden", WriteSamples.leavingHidden)

    @Test
    fun actionsProgressHiddenLargeFont() =
        ScreenshotMatrix.capture("write-actions-progress-hidden-large-font", phone, height = 1100, width = 360, fontScale = 2f) {
            Column(Modifier.padding(16.dp)) { MachineActions(WriteSamples.leavingHidden, {}) }
        }

    @Test
    fun actionsProgressEndedHidden() = actions("write-actions-progress-ended", WriteSamples.backHidden)

    @Test
    fun actionsLargeFont() = ScreenshotMatrix.capture("write-actions-large-font", phone, height = 1100, width = 360, fontScale = 2f) {
        AtSampleTime { Column(Modifier.padding(16.dp)) { MachineActions(WriteSamples.lastUnknown, {}) } }
    }

    @Test
    fun rebootSheet() = over("write-sheet-reboot", WriteSamples.reboot)

    /** The demo asks for the same steps, and says beside the consequence that it is the demo. */
    @Test
    fun demo() {
        over("write-sheet-demo", WriteSamples.demoReboot)
        largeFont("write-sheet-demo-large-font", WriteSamples.demoReboot)
        over("write-sheet-demo-shutdown", WriteSamples.demoShutdown, phone)
        largeFont("write-sheet-demo-shutdown-large-font", WriteSamples.demoShutdown)
        over("write-progress-demo", WriteSamples.demoLeaving, phone)
        over("write-progress-demo-off", WriteSamples.demoOff, phone)
    }

    /**
     * A phone held sideways with the on-screen keyboard open, at the normal font size and at twice it: the machine's name,
     * what is typed and the button stand above the keyboard.
     */
    @Test
    fun rebootSheetAboveTheKeyboard() {
        val typed = WriteSamples.rebootTyped
        for ((name, scale) in listOf("write-sheet-keyboard" to 1f, "write-sheet-keyboard-large-font" to 2f)) {
            ScreenshotMatrix.capture(
                name,
                listOf(ScreenshotSize.EXPANDED),
                height = 411,
                width = 923,
                fontScale = scale,
                interact = { onNodeWithTag(TYPED_FIELD_TAG).performSemanticsAction(SemanticsActions.RequestFocus) },
            ) {
                FakeInsets(keyboard = 230) { MachineScreenWithWrites(WriteSamples.workerState.copy(route = typed.route), {}, typed, {}) }
            }
        }
    }

    /** A phone held upright at twice the font size: the button has no room beside the field, and names the whole machine below it. */
    @Test
    fun rebootSheetAboveTheKeyboardUpright() {
        val typed = WriteSamples.rebootTyped
        ScreenshotMatrix.capture(
            "write-sheet-keyboard-upright-large-font",
            phone,
            height = 860,
            width = 411,
            fontScale = 2f,
            interact = { onNodeWithTag(TYPED_FIELD_TAG).performSemanticsAction(SemanticsActions.RequestFocus) },
        ) {
            FakeInsets(keyboard = 300) { MachineScreenWithWrites(WriteSamples.workerState.copy(route = typed.route), {}, typed, {}) }
        }
    }

    @Test
    fun shutdownSheet() = over("write-sheet-shutdown", WriteSamples.shutdown)

    @Test
    fun controlPlaneSheet() = over("write-sheet-control-plane", WriteSamples.controlPlaneReboot, machine = MachineSamples.controlPlane)

    @Test
    fun quorumSheet() = over("write-sheet-quorum", WriteSamples.controlPlaneQuorum, phone, machine = MachineSamples.controlPlane)

    @Test
    fun onlyControlPlaneSheet() = over(
        "write-sheet-only-control-plane",
        WriteSamples.onlyControlPlane,
        phone,
        machine = MachineSamples.controlPlane,
    )

    @Test
    fun sheetAfterUnknown() = over("write-sheet-after-unknown", WriteSamples.afterUnknown)

    @Test
    fun otherMachineSheet() = over("write-sheet-other-machine", WriteSamples.otherMachine, phone)

    @Test
    fun unverifiedSheet() = over("write-sheet-unverified", WriteSamples.unverified, phone)

    @Test
    fun unusualHostnameSheet() = over("write-sheet-unusual-hostname", WriteSamples.unusualHostname, phone)

    @Test
    fun sheetsLargeFont() {
        largeFont("write-sheet-reboot-large-font", WriteSamples.reboot)
        largeFont("write-sheet-quorum-large-font", WriteSamples.controlPlaneQuorum, height = 2000)
    }

    @Test
    fun progressSending() = over("write-progress-sending", WriteSamples.sending, phone)

    @Test
    fun progressLeaving() = over("write-progress-leaving", WriteSamples.leaving)

    @Test
    fun progressOutOfReach() = over("write-progress-out-of-reach", WriteSamples.outOfReach, phone)

    @Test
    fun progressSettling() = over("write-progress-settling", WriteSamples.settling, phone)

    @Test
    fun progressNotSentForAnEarlierWrite() = over("write-progress-not-sent-earlier", WriteSamples.earlierNotSent, phone)

    @Test
    fun progressBack() = over("write-progress-back", WriteSamples.back, phone)

    @Test
    fun progressOff() = over("write-progress-off", WriteSamples.off, phone)

    @Test
    fun progressMaybeOff() = over("write-progress-maybe-off", WriteSamples.maybeOff, phone)

    @Test
    fun progressUnconfirmed() = over("write-progress-unconfirmed", WriteSamples.unconfirmed, phone)

    @Test
    fun progressNoRestartSeen() = over("write-progress-no-restart-seen", WriteSamples.noRestartSeen, phone)

    @Test
    fun progressRefused() = over("write-progress-refused", WriteSamples.refused, phone)

    @Test
    fun progressUnknown() = over("write-progress-unknown", WriteSamples.unknown)

    @Test
    fun progressNotSent() = over("write-progress-not-sent", WriteSamples.notSent, phone)

    @Test
    fun progressNotSentForEtcd() = over(
        "write-progress-not-sent-etcd",
        WriteSamples.etcdNotSent,
        phone,
        machine = MachineSamples.controlPlane,
    )

    @Test
    fun progressLargeFont() {
        largeFont("write-progress-unknown-large-font", WriteSamples.unknown)
    }
}
