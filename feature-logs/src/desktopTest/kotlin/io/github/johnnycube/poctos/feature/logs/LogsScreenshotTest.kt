package io.github.johnnycube.poctos.feature.logs

import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.LargeRows
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import kotlin.test.Test

class LogsScreenshotTest {
    private val phone = listOf(ScreenshotSize.COMPACT)

    /** Following a service's log: wrapped on a phone, a line to a row with the toolbar in one row on wider windows. */
    @Test
    fun serviceLog() = ScreenshotMatrix.capture("logs") { LogsScreen(LogSamples.kubelet, {}, { true }) }

    /** A phone held sideways at twice the font size: the log has the whole height once its header is scrolled away. */
    @Test
    fun sideways() {
        ScreenshotMatrix.captureSideways("logs") { LogsScreen(LogSamples.kubelet, {}, { true }) }
        ScreenshotMatrix.captureSideways(
            "logs-scrolled",
            interact = { onRoot().performTouchInput { swipeUp(startY = bottom - 10, endY = top + 10) } },
        ) { LogsScreen(LogSamples.paused, {}, { true }) }
    }

    @Test
    fun kernelLog() = ScreenshotMatrix.capture("logs-kernel") { LogsScreen(LogSamples.kernel, {}, { true }) }

    /** The app's setting Rows and keys on Large: fewer lines, each in the middle of a whole touch target. */
    @Test
    fun largeRows() {
        ScreenshotMatrix.capture("logs-large-rows") { LargeRows { LogsScreen(LogSamples.kubelet, {}, { true }) } }
        ScreenshotMatrix.capture("logs-paused-large-rows", phone) { LargeRows { LogsScreen(LogSamples.paused, {}, { true }) } }
        ScreenshotMatrix.captureLargeFont("logs-large-rows", height = 900) { LargeRows { LogsScreen(LogSamples.paused, {}, { true }) } }
    }

    /** Paused: Follow off, the pill with the count, the note for what the buffer let go and the marker of a skip. */
    @Test
    fun paused() = ScreenshotMatrix.capture("logs-paused") { LogsScreen(LogSamples.paused, {}, { true }) }

    @Test
    fun filtered() = ScreenshotMatrix.capture("logs-filtered") { LogsScreen(LogSamples.filtered, {}, { true }) }

    @Test
    fun filteredEmpty() = ScreenshotMatrix.capture("logs-filtered-empty", phone) { LogsScreen(LogSamples.filteredEmpty, {}, { true }) }

    @Test
    fun waiting() = ScreenshotMatrix.capture("logs-quiet", phone) { LogsScreen(LogSamples.quiet, {}, { true }) }

    /** The stream ended: the lines stay under the banner with Follow again. */
    @Test
    fun ended() = ScreenshotMatrix.capture("logs-ended") { LogsScreen(LogSamples.ended, {}, { true }) }

    @Test
    fun endedEmpty() = ScreenshotMatrix.capture("logs-ended-empty", phone) { LogsScreen(LogSamples.endedEmpty, {}, { true }) }

    @Test
    fun followedAgain() = ScreenshotMatrix.capture("logs-followed-again", phone) { LogsScreen(LogSamples.followedAgain, {}, { true }) }

    /** The stream broke while lines were shown: the failure over them, calm, and Follow again. */
    @Test
    fun broke() = ScreenshotMatrix.capture("logs-broke") { LogsScreen(LogSamples.broke, {}, { true }) }

    @Test
    fun refused() = ScreenshotMatrix.capture("logs-refused", phone) { LogsScreen(LogSamples.refused, {}, { true }) }

    @Test
    fun localNetwork() = ScreenshotMatrix.capture("logs-local-network", phone) { LogsScreen(LogSamples.localNetwork, {}, { true }) }

    @Test
    fun tlsVersion() = ScreenshotMatrix.capture("logs-tls-version", phone) { LogsScreen(LogSamples.tlsVersion, {}, { true }) }

    /** One line in full: a sheet on a phone, a popover on wider windows. */
    @Test
    fun lineOpen() = ScreenshotMatrix.capture("logs-line") { LogsScreen(LogSamples.lineOpen, {}, { true }) }

    @Test
    fun copied() = ScreenshotMatrix.capture("logs-copied", phone) { LogsScreen(LogSamples.copiedNewest, {}, { true }) }

    /** Android refused the copy: said in the notice's place, in words of its own. */
    @Test
    fun copyRefused() = ScreenshotMatrix.capture("logs-copy-refused", phone) { LogsScreen(LogSamples.copyRefused, {}, { true }) }

    /**
     * The log in the pane beside its machine, at the width the shell gives it (the shell cannot show feature screens in
     * its own tests): 55 % of a medium window, 62 % of an expanded one, with the layout class of the window.
     */
    @Test
    fun besideItsMachine() {
        ScreenshotMatrix.capture("logs-pane", listOf(ScreenshotSize.MEDIUM), width = 396) { LogsScreen(LogSamples.kubelet, {}, { true }) }
        ScreenshotMatrix.capture("logs-pane-expanded", listOf(ScreenshotSize.EXPANDED), width = 794) {
            LogsScreen(LogSamples.paused, {}, { true })
        }
    }

    /** The largest font on a narrow phone: the toolbar wraps, nothing is cut, the failure is shown whole. */
    @Test
    fun largeFontOnANarrowPhone() {
        ScreenshotMatrix.capture("logs-large-font", phone, width = 320, fontScale = 2f) { LogsScreen(LogSamples.paused, {}, { true }) }
        ScreenshotMatrix.capture("logs-broke-large-font", phone, width = 320, fontScale = 2f) { LogsScreen(LogSamples.broke, {}, { true }) }
        ScreenshotMatrix.capture("logs-failed-large-font", phone, width = 320, height = 1100, fontScale = 2f) {
            LogsScreen(LogSamples.localNetwork, {}, { true })
        }
    }

    /** A large font on a wider window stacks the filter over the toggles too, as a phone does. */
    @Test
    fun largeFontOnAWiderWindow() = ScreenshotMatrix.capture("logs-wide-large-font", listOf(ScreenshotSize.MEDIUM), fontScale = 2f) {
        LogsScreen(LogSamples.kubelet, {}, { true })
    }

    /** Beside its machine on a phone held sideways, while the filter is typed: the title and the count come back with the height. */
    @Test
    fun keyboardOnAPhoneHeldSideways() =
        ScreenshotMatrix.capture("logs-sideways-keyboard", listOf(ScreenshotSize.EXPANDED), height = 335, width = 483) {
            FakeInsets(keyboard = 227) { LogsScreen(LogSamples.filtered, {}, { true }) }
        }
}
