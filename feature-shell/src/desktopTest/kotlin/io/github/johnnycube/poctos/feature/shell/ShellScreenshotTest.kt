package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockScreen
import io.github.johnnycube.poctos.feature.shell.lock.LockScreenState
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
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
}
