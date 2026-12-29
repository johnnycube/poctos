package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.feature.shell.about.AboutScreen
import io.github.johnnycube.poctos.feature.shell.about.AboutState
import io.github.johnnycube.poctos.feature.shell.about.AboutTags
import io.github.johnnycube.poctos.feature.shell.home.HomeScreen
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.feature.shell.licences.LicenceFiles
import io.github.johnnycube.poctos.feature.shell.licences.LicenceTextScreen
import io.github.johnnycube.poctos.feature.shell.licences.LicencesScreen
import io.github.johnnycube.poctos.feature.shell.licences.LicencesState
import io.github.johnnycube.poctos.feature.shell.licences.LicencesTags
import io.github.johnnycube.poctos.feature.shell.settings.SettingsScreen
import io.github.johnnycube.poctos.feature.shell.settings.SettingsState
import io.github.johnnycube.poctos.feature.shell.settings.SettingsTags
import io.github.johnnycube.poctos.ui.testing.assertRoomForTheTaskbar
import kotlin.test.Test

/** The last entry of each of the shell's own screens scrolls clear of the taskbar that floats over a tablet's window. */
class ListEndTest {
    @Test
    fun theEndOfHomeScrollsClearOfAFloatingTaskbar() {
        val clusters = (1..20).map {
            ShellSamples.rows.first().run { copy(badge = badge.copy(id = ClusterId("lab-$it"), name = "lab-$it")) }
        }
        assertRoomForTheTaskbar(hasTestTag(HomeTags.LIST), least = 16.dp) { HomeScreen(clusters, true, {}) }
    }

    @Test
    fun theEndOfAboutScrollsClearOfAFloatingTaskbar() =
        assertRoomForTheTaskbar(hasTestTag(AboutTags.SCREEN), least = 24.dp) { AboutScreen(AboutState("1.0.0"), {}) }

    @Test
    fun theLastLicenceScrollsClearOfAFloatingTaskbar() = assertRoomForTheTaskbar(hasTestTag(LicencesTags.LIST), least = 16.dp) {
        LicencesScreen(LicencesState(LicenceFiles.list.list), {})
    }

    @Test
    fun theEndOfALicenceTextScrollsClearOfAFloatingTaskbar() {
        val text = LicenceFiles.text("wire")
        assertRoomForTheTaskbar(hasTestTag(LicencesTags.TEXT_LIST), least = 24.dp) { LicenceTextScreen(text, {}) }
    }

    /** In less height than the window has, or it would have nothing to scroll. */
    @Test
    fun theEndOfTheSettingsScrollsClearOfAFloatingTaskbar() = assertRoomForTheTaskbar(hasTestTag(SettingsTags.SCREEN), least = 24.dp) {
        Box { SettingsScreen(SettingsState(), {}, Modifier.height(150.dp)) }
    }
}
