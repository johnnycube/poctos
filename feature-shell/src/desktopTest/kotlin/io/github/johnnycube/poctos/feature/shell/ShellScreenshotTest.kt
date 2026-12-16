package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockScreen
import io.github.johnnycube.poctos.feature.shell.lock.LockScreenState
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import kotlin.test.Test

class ShellScreenshotTest {
    @Test
    fun home() = ScreenshotMatrix.capture("home") { ShellScreen(ShellSamples.home, onIntent = {}) }

    @Test
    fun homeManaging() = ScreenshotMatrix.capture("home-managing") { ShellScreen(ShellSamples.managing, onIntent = {}) }

    @Test
    fun homeEmpty() = ScreenshotMatrix.capture("home-empty") { ShellScreen(ShellSamples.empty, onIntent = {}) }

    @Test
    fun homeRemoval() = ScreenshotMatrix.capture("home-removal") { ShellScreen(ShellSamples.removal, onIntent = {}) }

    /** The chrome around a feature route, and from medium on the pane beside a list; both are stand-ins here. */
    @Test
    fun clusterChrome() = ScreenshotMatrix.capture("cluster-chrome") {
        ShellScreen(
            ShellSamples.members,
            onIntent = {},
            routeContent = { route -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(route.toString()) } },
            emptyDetail = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("empty detail") } },
        )
    }

    /** A phone held sideways at twice the font size, with its camera hole at the left: one pane, and nothing under the hole. */
    @Test
    fun sideways() {
        ScreenshotMatrix.captureSideways("home") { FakeInsets(cutoutLeft = 52) { ShellScreen(ShellSamples.home, onIntent = {}) } }
        ScreenshotMatrix.captureSideways("cluster-chrome") {
            FakeInsets(cutoutLeft = 52) {
                ShellScreen(
                    ShellSamples.members,
                    onIntent = {},
                    routeContent = { route -> Text(route.toString()) },
                    emptyDetail = { Text("empty detail") },
                )
            }
        }
    }

    @Test
    fun lock() = ScreenshotMatrix.capture("lock") { LockScreen(LockScreenState(softwareKeys = true), onIntent = {}) }

    @Test
    fun lockInvalidated() = ScreenshotMatrix.capture("lock-invalidated") {
        LockScreen(LockScreenState(failure = LockFailure.KEY_INVALIDATED), onIntent = {})
    }

    /**
     * Twice the font size on a 320 dp phone: Home with its title below Manage and Add cluster, Home while managing with
     * Remove below each row's text, the removal sheet scrolled to its buttons, the empty Home, and the lock with its one
     * action.
     */
    @Test
    fun largeFontOnANarrowPhone() {
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("home-large-font", phone, height = 900, width = 320, fontScale = 2f) {
            ShellScreen(ShellSamples.home, onIntent = {})
        }
        ScreenshotMatrix.capture("home-managing-large-font", phone, height = 900, width = 320, fontScale = 2f) {
            ShellScreen(ShellSamples.managing, onIntent = {})
        }
        ScreenshotMatrix.capture(
            "home-removal-large-font",
            phone,
            height = 640,
            width = 320,
            fontScale = 2f,
            interact = { onNodeWithTag(HomeTags.CONFIRM_REMOVAL).performScrollTo() },
        ) { ShellScreen(ShellSamples.removal, onIntent = {}) }
        ScreenshotMatrix.capture("home-empty-large-font", phone, height = 640, width = 320, fontScale = 2f) {
            ShellScreen(ShellSamples.empty, onIntent = {})
        }
        ScreenshotMatrix.capture("lock-large-font", phone, ScreenshotTheme.entries, height = 900, width = 320, fontScale = 2f) {
            LockScreen(LockScreenState(softwareKeys = true), onIntent = {})
        }
    }
}
