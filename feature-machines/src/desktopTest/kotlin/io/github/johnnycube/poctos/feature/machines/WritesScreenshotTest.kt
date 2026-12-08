package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import kotlin.test.Test

/**
 * The writes of a machine (spec, "Writes"): its Actions, the sheets over the machine screen in the overlay of each size
 * class, and the progress after a write, also at twice the font size on a phone.
 */
class WritesScreenshotTest {
    private val phone = listOf(ScreenshotSize.COMPACT)

    private fun actions(name: String, state: MachineWritesState, height: Int = 420) = ScreenshotMatrix.capture(name, phone, height = height) {
        Column(Modifier.padding(16.dp)) { MachineActions(state, {}) }
    }

    private fun over(name: String, state: MachineWritesState, sizes: List<ScreenshotSize> = ScreenshotSize.entries, machine: MachineState = WriteSamples.workerState) =
        ScreenshotMatrix.capture(name, sizes) { MachineScreenWithWrites(machine.copy(route = state.route), {}, state, {}) }

    private fun largeFont(name: String, state: MachineWritesState, height: Int = 1400) =
        ScreenshotMatrix.capture(name, phone, height = height, width = 360, fontScale = 2f) {
            MachineScreenWithWrites(WriteSamples.workerState.copy(route = state.route), {}, state, {})
        }

    @Test
    fun actionsWindowClosed() = actions("write-actions-closed", WriteSamples.closed)

    @Test
    fun actionsWindowOpen() = actions("write-actions-open", WriteSamples.open)

    @Test
    fun actionsOperator() = actions("write-actions-operator", WriteSamples.operator)

    @Test
    fun actionsReader() = actions("write-actions-reader", WriteSamples.reader, height = 240)

    @Test
    fun actionsPromptFailed() = actions("write-actions-prompt-failed", WriteSamples.promptFailed)

    /** The last write's outcome is unknown: the glyph and the words, and no retry anywhere. */
    @Test
    fun actionsLastUnknown() = actions("write-actions-last-unknown", WriteSamples.lastUnknown)

    @Test
    fun actionsLastAccepted() = actions("write-actions-last-accepted", WriteSamples.lastAccepted)

    @Test
    fun actionsLargeFont() = ScreenshotMatrix.capture("write-actions-large-font", phone, height = 1100, width = 360, fontScale = 2f) {
        Column(Modifier.padding(16.dp)) { MachineActions(WriteSamples.lastUnknown, {}) }
    }

    @Test
    fun rebootSheet() = over("write-sheet-reboot", WriteSamples.reboot)

    @Test
    fun shutdownSheet() = over("write-sheet-shutdown", WriteSamples.shutdown)

    @Test
    fun upgradeSheet() = over("write-sheet-upgrade", WriteSamples.upgrade)

    @Test
    fun upgradeSheetEmpty() = over("write-sheet-upgrade-empty", WriteSamples.upgradeEmpty, phone)

    @Test
    fun controlPlaneSheet() = over("write-sheet-control-plane", WriteSamples.controlPlaneReboot, machine = MachineSamples.controlPlane)

    @Test
    fun quorumSheet() = over("write-sheet-quorum", WriteSamples.controlPlaneQuorum, phone, machine = MachineSamples.controlPlane)

    @Test
    fun sheetAfterUnknown() = over("write-sheet-after-unknown", WriteSamples.afterUnknown)

    @Test
    fun otherMachineSheet() = over("write-sheet-other-machine", WriteSamples.otherMachine, phone)

    @Test
    fun unverifiedSheet() = over("write-sheet-unverified", WriteSamples.unverified, phone)

    @Test
    fun unusualHostnameSheet() = over("write-sheet-unusual-hostname", WriteSamples.unusualHostname, phone)

    @Test
    fun upgradeFromAMirrorSheet() = over("write-sheet-upgrade-mirror", WriteSamples.upgradeMirror, phone)

    @Test
    fun sheetsLargeFont() {
        largeFont("write-sheet-reboot-large-font", WriteSamples.reboot)
        largeFont("write-sheet-upgrade-large-font", WriteSamples.upgrade, height = 2400)
        largeFont("write-sheet-quorum-large-font", WriteSamples.controlPlaneQuorum, height = 2000)
    }

    @Test
    fun progressSending() = over("write-progress-sending", WriteSamples.sending, phone)

    @Test
    fun progressLeaving() = over("write-progress-leaving", WriteSamples.leaving)

    @Test
    fun progressOutOfReach() = over("write-progress-out-of-reach", WriteSamples.outOfReach, phone)

    @Test
    fun progressBack() = over("write-progress-back", WriteSamples.back, phone)

    @Test
    fun progressOff() = over("write-progress-off", WriteSamples.off, phone)

    @Test
    fun progressMaybeOff() = over("write-progress-maybe-off", WriteSamples.maybeOff, phone)

    @Test
    fun progressNoRestartSeen() = over("write-progress-no-restart-seen", WriteSamples.noRestartSeen, phone)

    @Test
    fun progressUpgraded() = over("write-progress-upgraded", WriteSamples.upgraded, phone)

    @Test
    fun progressUpgradeMismatch() = over("write-progress-upgrade-mismatch", WriteSamples.upgradeMismatch, phone)

    @Test
    fun progressRefused() = over("write-progress-refused", WriteSamples.refused, phone)

    @Test
    fun progressUnknown() = over("write-progress-unknown", WriteSamples.unknown)

    @Test
    fun progressNotSent() = over("write-progress-not-sent", WriteSamples.notSent, phone)

    @Test
    fun progressLargeFont() {
        largeFont("write-progress-unknown-large-font", WriteSamples.unknown)
        largeFont("write-progress-upgraded-large-font", WriteSamples.upgraded)
    }
}
