package io.github.johnnycube.poctos.feature.shell.settings

import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.feature.shell.ShellSamples
import io.github.johnnycube.poctos.feature.shell.ShellScreen
import io.github.johnnycube.poctos.feature.shell.ShellState
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import kotlin.test.Test

class SettingsScreenshotTest {
    /** In the shell, as the app shows it: with the dock on a phone, the rail and the breadcrumb on a tablet. */
    @Test
    fun defaults() = ScreenshotMatrix.capture("settings") {
        val stack = DrillStack(Route.Home).push(Route.Settings)
        ShellScreen(ShellState(ready = true, clusters = ShellSamples.rows, stack = stack), onIntent = {
        }) { SettingsScreen(SettingsState(), onIntent = {}) }
    }

    @Test
    fun notSaved() = ScreenshotMatrix.capture("settings-not-saved", listOf(ScreenshotSize.COMPACT), height = 420) {
        SettingsScreen(SettingsState(notSaved = TalosFailure.Unexpected("The settings could not be saved on this device")), onIntent = {})
    }

    /** Font scale 2 at 320 dp: everything wraps between words, nothing is cut. */
    @Test
    fun largeFont() = ScreenshotMatrix.captureLargeFont("settings", height = 900) {
        SettingsScreen(SettingsState(RowSize.LARGE), onIntent = {})
    }
}
