package io.github.johnnycube.poctos.feature.shell.licences

import io.github.johnnycube.poctos.feature.shell.ShellSamples
import io.github.johnnycube.poctos.feature.shell.ShellScreen
import io.github.johnnycube.poctos.feature.shell.ShellState
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import kotlin.test.Test

class LicencesScreenshotTest {
    @Test
    fun list() = ScreenshotMatrix.capture("licences") { LicencesScreen(LicenceFiles.list, onIntent = {}) }

    @Test
    fun text() = ScreenshotMatrix.capture("licence-text") { LicenceTextScreen(LicenceFiles.text("bouncycastle"), onBack = {}) }

    @Test
    fun textWithTwoFiles() = ScreenshotMatrix.capture("licence-text-two-files") { LicenceTextScreen(LicenceFiles.text("jetbrains-mono"), onBack = {}) }

    /** Twice the font size on a 320 dp phone: the list, and the texts with their table. */
    @Test
    fun largeFontOnANarrowPhone() {
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("licences-large-font", phone, height = 900, width = 320, fontScale = 2f) {
            LicencesScreen(LicenceFiles.list, onIntent = {})
        }
        ScreenshotMatrix.capture("licence-text-large-font", phone, height = 900, width = 320, fontScale = 2f) {
            LicenceTextScreen(LicenceFiles.text("bouncycastle"), onBack = {})
        }
        ScreenshotMatrix.capture("licence-text-notice-large-font", phone, height = 900, width = 320, fontScale = 2f) {
            LicenceTextScreen(LicenceFiles.text("jetbrains-mono"), onBack = {})
        }
    }

    /** The list beside the text on an expanded window, as the shell lays them out; the row of the open text is marked. */
    @Test
    fun twoPanes() = ScreenshotMatrix.capture("licences-two-pane", listOf(ScreenshotSize.EXPANDED)) {
        val stack = DrillStack(Route.Home).push(Route.Licences).push(Route.LicenceText("bouncycastle"))
        ShellScreen(ShellState(ready = true, clusters = ShellSamples.rows, stack = stack), onIntent = {}) { route ->
            when (route) {
                Route.Licences -> LicencesScreen(LicencesState.Ready(LicenceFiles.list.sections, "bouncycastle"), onIntent = {})
                is Route.LicenceText -> LicenceTextScreen(LicenceFiles.text(route.entry), onBack = {})
                else -> Unit
            }
        }
    }

    @Test
    fun unreadable() = ScreenshotMatrix.capture("licences-unreadable", listOf(ScreenshotSize.COMPACT)) {
        LicencesScreen(LicencesState.Unavailable, onIntent = {})
    }
}
