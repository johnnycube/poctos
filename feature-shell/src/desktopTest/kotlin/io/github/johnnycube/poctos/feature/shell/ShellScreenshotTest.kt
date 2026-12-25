package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreen
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreenState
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

    /** Twice the font size on a 320 dp phone with a machine open: the dock is the only place that names the cluster there. */
    @Test
    fun clusterChromeAtALargeFont() = ScreenshotMatrix.captureLargeFont("cluster-chrome", height = 640) {
        ShellScreen(ShellSamples.machine, onIntent = {}, routeContent = { route ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(route::class.simpleName.orEmpty()) }
        })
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

    /** The demo cluster is marked by a word on Home, in every chrome and in the band above its screens; its removal has its own text. */
    @Test
    fun demo() {
        ScreenshotMatrix.capture("home-demo") { ShellScreen(ShellSamples.homeWithDemo, onIntent = {}) }
        ScreenshotMatrix.captureLargeFont("home-demo") { ShellScreen(ShellSamples.homeWithDemo, onIntent = {}) }
        ScreenshotMatrix.capture("demo-chrome") { DemoScreen(ShellSamples.demoMembers) }
        ScreenshotMatrix.capture("demo-chrome-machine") { DemoScreen(ShellSamples.demoMachine) }
        ScreenshotMatrix.captureLargeFont("demo-chrome", height = 640) { DemoScreen(ShellSamples.demoMachine) }
        ScreenshotMatrix.captureSideways("demo-chrome") { FakeInsets(cutoutLeft = 52) { DemoScreen(ShellSamples.demoMembers) } }
        ScreenshotMatrix.capture("demo-removal") { ShellScreen(ShellSamples.demoRemoval, onIntent = {}) }
        ScreenshotMatrix.captureLargeFont("demo-failed", listOf(ScreenshotTheme.DARK), height = 900) {
            ShellScreen(ShellSamples.empty.copy(demoFailed = true), onIntent = {})
        }
    }

    @Composable
    private fun DemoScreen(state: ShellState) = ShellScreen(
        state,
        onIntent = {},
        routeContent = { route ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(route::class.simpleName.orEmpty()) }
        },
        emptyDetail = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("empty detail") } },
    )

    @Test
    fun lock() = ScreenshotMatrix.capture("lock") { LockScreen(LockScreenState(softwareKeys = true), onIntent = {}) }

    @Test
    fun lockInvalidated() = ScreenshotMatrix.capture("lock-invalidated") {
        LockScreen(LockScreenState(failure = LockFailure.KEY_INVALIDATED), onIntent = {})
    }

    @Test
    fun lockDamaged() = ScreenshotMatrix.capture("lock-damaged") {
        LockScreen(LockScreenState(failure = LockFailure.DAMAGED), onIntent = {})
    }

    @Test
    fun lockFailed() {
        ScreenshotMatrix.capture("lock-failed") { LockScreen(LockScreenState(failure = LockFailure.FAILED), onIntent = {}) }
        ScreenshotMatrix.captureLargeFont("lock-failed", listOf(ScreenshotTheme.DARK), height = 1100) {
            LockScreen(LockScreenState(failure = LockFailure.FAILED), onIntent = {})
        }
    }

    /** One look for the other messages, all of the same shape. */
    @Test
    fun lockMessages() = listOf(
        LockFailure.NO_SCREEN_LOCK,
        LockFailure.TOO_MANY_TRIES,
        LockFailure.PROMPT_CLOSED,
        LockFailure.FILE_UNAVAILABLE,
        LockFailure.RESET_INCOMPLETE,
        LockFailure.SOFTWARE_KEYS,
    ).forEach { failure ->
        ScreenshotMatrix.capture(
            "lock-${failure.name.lowercase().replace('_', '-')}",
            listOf(ScreenshotSize.COMPACT),
            listOf(ScreenshotTheme.DARK),
        ) { LockScreen(LockScreenState(failure = failure), onIntent = {}) }
    }

    /** The one message after which nothing more can be done, so it has to be readable for everybody. */
    @Test
    fun softwareKeysLargeFont() {
        ScreenshotMatrix.captureLargeFont("lock-software-keys", listOf(ScreenshotTheme.DARK), height = 900) {
            LockScreen(LockScreenState(failure = LockFailure.SOFTWARE_KEYS), onIntent = {})
        }
        ScreenshotMatrix.captureSideways("lock-software-keys") {
            LockScreen(LockScreenState(failure = LockFailure.SOFTWARE_KEYS), onIntent = {})
        }
        ScreenshotMatrix.captureLargeFont("database-software-keys", listOf(ScreenshotTheme.DARK), height = 900) {
            DatabaseScreen(DatabaseScreenState(mayPass = false, softwareKeys = true), onIntent = {})
        }
    }

    @Test
    fun homeListLost() {
        val empty = ShellSamples.empty.copy(listLost = true)
        ScreenshotMatrix.capture("home-list-lost") { ShellScreen(empty, onIntent = {}) }
        ScreenshotMatrix.captureLargeFont("home-list-lost", listOf(ScreenshotTheme.DARK)) { ShellScreen(empty, onIntent = {}) }
        // Clusters were imported again and the notice was not answered yet.
        ScreenshotMatrix.capture("home-list-lost-imported", listOf(ScreenshotSize.COMPACT)) {
            ShellScreen(ShellSamples.home.copy(listLost = true), onIntent = {})
        }
    }

    @Test
    fun database() {
        val passing = DatabaseScreenState(mayPass = true)
        val lasting = DatabaseScreenState(mayPass = false)
        ScreenshotMatrix.capture("database-failed-passing") { DatabaseScreen(passing, onIntent = {}) }
        ScreenshotMatrix.capture("database-failed-after-loss", listOf(ScreenshotSize.COMPACT)) {
            DatabaseScreen(passing.copy(listLost = true), onIntent = {})
        }
        ScreenshotMatrix.capture("database-failed-lasting") { DatabaseScreen(lasting, onIntent = {}) }
        ScreenshotMatrix.capture("database-software-keys", listOf(ScreenshotSize.COMPACT)) {
            DatabaseScreen(lasting.copy(softwareKeys = true), onIntent = {})
        }
        ScreenshotMatrix.capture("database-start-over") { DatabaseScreen(lasting.copy(asking = true), onIntent = {}) }
        ScreenshotMatrix.captureLargeFont("database-failed-lasting", listOf(ScreenshotTheme.DARK)) {
            DatabaseScreen(lasting, onIntent = {})
        }
        ScreenshotMatrix.captureLargeFont("database-start-over", listOf(ScreenshotTheme.DARK)) {
            DatabaseScreen(lasting.copy(asking = true), onIntent = {})
        }
        ScreenshotMatrix.captureSideways("database-failed-lasting") { DatabaseScreen(lasting, onIntent = {}) }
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
        ScreenshotMatrix.captureSideways("home-empty") { ShellScreen(ShellSamples.empty, onIntent = {}) }
        ScreenshotMatrix.capture("lock-large-font", phone, ScreenshotTheme.entries, height = 900, width = 320, fontScale = 2f) {
            LockScreen(LockScreenState(softwareKeys = true), onIntent = {})
        }
    }
}
