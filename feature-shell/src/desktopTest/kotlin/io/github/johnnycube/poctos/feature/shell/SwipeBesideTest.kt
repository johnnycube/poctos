package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.feature.shell.about.AboutScreen
import io.github.johnnycube.poctos.feature.shell.about.AboutState
import io.github.johnnycube.poctos.feature.shell.about.AboutTags
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreen
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreenState
import io.github.johnnycube.poctos.feature.shell.home.HomeScreen
import io.github.johnnycube.poctos.feature.shell.licences.LicenceFiles
import io.github.johnnycube.poctos.feature.shell.licences.LicenceTextScreen
import io.github.johnnycube.poctos.feature.shell.licences.LicencesScreen
import io.github.johnnycube.poctos.feature.shell.licences.LicencesState
import io.github.johnnycube.poctos.feature.shell.licences.LicencesTags
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockScreen
import io.github.johnnycube.poctos.feature.shell.lock.LockScreenState
import io.github.johnnycube.poctos.feature.shell.settings.SettingsScreen
import io.github.johnnycube.poctos.feature.shell.settings.SettingsState
import io.github.johnnycube.poctos.feature.shell.settings.SettingsTags
import io.github.johnnycube.poctos.ui.testing.assertScrollsBesideItsText
import kotlin.test.Test

/** The lines of a page are narrower than a wide window, but all of the pane scrolls it. */
class SwipeBesideTest {
    @Test
    fun aSwipeBesideAboutScrollsIt() =
        assertScrollsBesideItsText(hasTestTag(AboutTags.SCREEN)) { AboutScreen(AboutState("1.0.0"), {}) }

    /** In less height than the window has, or it would have nothing to scroll. */
    @Test
    fun aSwipeBesideTheSettingsScrollsThem() = assertScrollsBesideItsText(hasTestTag(SettingsTags.SCREEN), height = 150) {
        Box { SettingsScreen(SettingsState(), {}, Modifier.height(150.dp)) }
    }

    @Test
    fun aSwipeBesideTheLicencesScrollsThem() = assertScrollsBesideItsText(hasTestTag(LicencesTags.LIST)) {
        LicencesScreen(LicencesState(LicenceFiles.list.list), {})
    }

    @Test
    fun aSwipeBesideALicenceTextScrollsIt() {
        val text = LicenceFiles.text("wire")
        assertScrollsBesideItsText(hasTestTag(LicencesTags.TEXT_LIST)) { LicenceTextScreen(text, {}) }
    }

    @Test
    fun aSwipeBesideTheTextOfAnEmptyHomeScrollsIt() =
        assertScrollsBesideItsText(hasScrollAction(), height = 240) { HomeScreen(emptyList(), ready = true, onIntent = {}) }

    @Test
    fun aSwipeBesideTheLockScreensTextScrollsIt() = assertScrollsBesideItsText(hasScrollAction(), height = 200) {
        LockScreen(LockScreenState(failure = LockFailure.SOFTWARE_KEYS), {})
    }

    @Test
    fun aSwipeBesideTheDatabasesTextScrollsIt() = assertScrollsBesideItsText(hasScrollAction(), height = 120) {
        DatabaseScreen(DatabaseScreenState(mayPass = false, softwareKeys = true), {})
    }
}
