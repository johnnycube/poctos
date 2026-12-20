package io.github.johnnycube.poctos.feature.shell.about

import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.feature.shell.ShellSamples
import io.github.johnnycube.poctos.feature.shell.ShellScreen
import io.github.johnnycube.poctos.feature.shell.ShellState
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import kotlin.test.Test

class AboutScreenshotTest {
    private val state = AboutState("1.0.0")

    /** In the shell, as the app shows it: with the dock on a phone, the rail and the breadcrumb on a tablet. */
    @Test
    fun about() = ScreenshotMatrix.capture("about") {
        val stack = DrillStack(Route.Home).push(Route.About)
        ShellScreen(ShellState(ready = true, clusters = ShellSamples.rows, stack = stack), onIntent = {
        }) { AboutScreen(state, onIntent = {}) }
    }

    /** The whole page at compact width, past what one phone screen shows. */
    @Test
    fun wholePage() = ScreenshotMatrix.capture("about-page", listOf(ScreenshotSize.COMPACT), height = 1180) {
        AboutScreen(state, onIntent = {})
    }

    @Test
    fun notOpened() = ScreenshotMatrix.capture("about-not-opened", listOf(ScreenshotSize.COMPACT), height = 1180) {
        AboutScreen(state.copy(notOpened = WebLink.SOURCE), onIntent = {})
    }

    /** Font scale 2 at 320 dp: every line and every address wraps, nothing is cut. */
    @Test
    fun largeFont() = ScreenshotMatrix.captureLargeFont("about", height = 4200) { AboutScreen(state, onIntent = {}) }
}
