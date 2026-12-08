package io.github.johnnycube.poctos.feature.shell.licences

import io.github.johnnycube.poctos.feature.shell.ShellSamples
import io.github.johnnycube.poctos.feature.shell.ShellScreen
import io.github.johnnycube.poctos.feature.shell.ShellState
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import kotlin.test.Test

/** The licence screens at compact and medium width in light and dark, beside each other on expanded, and with large text. */
class LicencesScreenshotTest {
    @Test
    fun list() = ScreenshotMatrix.capture("licences", sizes = listOf(ScreenshotSize.COMPACT, ScreenshotSize.MEDIUM)) {
        LicencesScreen(LicenceFiles.list, onIntent = {})
    }

    /** Compact and medium show the text on its own; expanded shows it beside the list, as the shell does. */
    @Test
    fun text() = ScreenshotMatrix.capture("licences-text", sizes = listOf(ScreenshotSize.COMPACT, ScreenshotSize.MEDIUM)) {
        LicenceTextScreen(LicenceFiles.text("jetbrains-mono"), onIntent = {})
    }

    /** The list beside the text on an expanded window, as the shell lays them out; the row of the open text is marked. */
    @Test
    fun besideTheList() = ScreenshotMatrix.capture("licences-pane", listOf(ScreenshotSize.EXPANDED)) {
        val stack = DrillStack(Route.Home).push(Route.Licences).push(Route.LicenceText("bouncycastle"))
        ShellScreen(ShellState(ready = true, clusters = ShellSamples.rows, stack = stack), onIntent = {}) { route ->
            when (route) {
                Route.Licences -> LicencesScreen(LicencesState(LicenceFiles.list.list, "bouncycastle"), onIntent = {})
                is Route.LicenceText -> LicenceTextScreen(LicenceFiles.text(route.entry), onIntent = {})
                else -> Unit
            }
        }
    }

    @Test
    fun unavailable() = ScreenshotMatrix.capture("licences-unavailable", listOf(ScreenshotSize.COMPACT)) {
        LicencesScreen(LicencesState(LicenceList.Unavailable), onIntent = {})
    }

    @Test
    fun textMissing() = ScreenshotMatrix.capture("licences-text-missing", listOf(ScreenshotSize.COMPACT)) {
        val entry = LicenceFiles.entry("bouncycastle")
        LicenceTextScreen(LicenceTextState.Ready(entry, entry.texts.map { LicenceBody(it, null) }), onIntent = {})
    }

    /** Font scale 2 at 320 dp: the list and the texts wrap, nothing is cut. */
    @Test
    fun largeFontList() = ScreenshotMatrix.captureLargeFont("licences", height = 2300) { LicencesScreen(LicenceFiles.list, onIntent = {}) }

    @Test
    fun largeFontText() = ScreenshotMatrix.captureLargeFont("licences-text", height = 2400) {
        LicenceTextScreen(LicenceFiles.text("jetbrains-mono"), onIntent = {})
    }
}
