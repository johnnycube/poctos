package io.github.johnnycube.poctos.feature.shell.licences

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
}
