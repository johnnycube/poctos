package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockScreen
import io.github.johnnycube.poctos.feature.shell.lock.LockScreenState
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import kotlin.test.Test

class ShellScreenshotTest {
    @Test
    fun home() = ScreenshotMatrix.capture("home") { ShellScreen(ShellSamples.home, onIntent = {}) }

    @Test
    fun homeEmpty() = ScreenshotMatrix.capture("home-empty") { ShellScreen(ShellSamples.empty, onIntent = {}) }

    @Test
    fun homeRemoval() = ScreenshotMatrix.capture("home-removal") { ShellScreen(ShellSamples.removal, onIntent = {}) }

    /** The chrome around a feature route; the route itself is a stand-in here. */
    @Test
    fun clusterChrome() = ScreenshotMatrix.capture("cluster-chrome") {
        ShellScreen(ShellSamples.members, onIntent = {}) { route ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(route.toString()) }
        }
    }

    @Test
    fun lock() = ScreenshotMatrix.capture("lock") { LockScreen(LockScreenState(softwareKeys = true), onIntent = {}) }

    @Test
    fun lockInvalidated() = ScreenshotMatrix.capture("lock-invalidated") {
        LockScreen(LockScreenState(failure = LockFailure.KEY_INVALIDATED), onIntent = {})
    }

    /** Twice the font size on a 320 dp phone: Home with its row actions, and the lock with its one action. */
    @Test
    fun largeFontOnANarrowPhone() {
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("home-large-font", phone, height = 900, width = 320) {
            LargeFont { ShellScreen(ShellSamples.home, onIntent = {}) }
        }
        ScreenshotMatrix.capture("lock-large-font", phone, ScreenshotTheme.entries, height = 900, width = 320) {
            LargeFont { LockScreen(LockScreenState(softwareKeys = true), onIntent = {}) }
        }
    }

    @Composable
    private fun LargeFont(content: @Composable () -> Unit) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f), content = content)
    }
}
