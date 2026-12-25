package io.github.johnnycube.poctos.feature.shell

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.feature.shell.about.AboutScreen
import io.github.johnnycube.poctos.feature.shell.about.AboutState
import io.github.johnnycube.poctos.feature.shell.about.AboutTags
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockIntent
import io.github.johnnycube.poctos.feature.shell.lock.LockScreen
import io.github.johnnycube.poctos.feature.shell.lock.LockScreenState
import io.github.johnnycube.poctos.feature.shell.lock.LockTags
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.context.ContextTags
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.keys.rememberFocusMemory
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.ProvideLayoutClass
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.focusedControl
import io.github.johnnycube.poctos.ui.testing.press
import io.github.johnnycube.poctos.ui.testing.walkByTab
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The shell, Home, About and the lock screen by keyboard alone. */
class ShellKeysUiTest {
    private val intents = mutableListOf<ShellIntent>()
    private var keys = ScreenKeys()

    private fun variant(size: ScreenshotSize) = ScreenshotVariant(size, ScreenshotTheme.DARK)

    private fun phone(content: @Composable () -> Unit, block: DesktopComposeUiTest.() -> Unit) =
        ScreenshotMatrix.render(variant(ScreenshotSize.COMPACT), content = { content() }, block = block)

    private val rows = ShellSamples.rows.map { it.badge.name }
    private val dock = listOf(ContextTags.HOME, ContextTags.ADD)
    private val rail = listOf(ContextTags.HOME) + rows.map(ContextTags::railCluster) + ContextTags.ADD

    @Composable
    private fun Shell(state: ShellState) = ShellScreen(state, intents::add, keys = keys) { route -> Text(route.toString()) }

    @Test
    fun homeIsWalkedInReadingOrderAtEveryWidth() {
        for (size in ScreenshotSize.entries) {
            for (managing in listOf(false, true)) {
                val state = if (managing) ShellSamples.managing else ShellSamples.home
                val list = rows.map { if (managing) HomeTags.remove(it) else HomeTags.cluster(it) }
                val home = listOf(HomeTags.MANAGE) + list + HomeTags.SETTINGS + HomeTags.ABOUT
                // A window of its own, or the focus of the last one would be brought back.
                keys = ScreenKeys()
                ScreenshotMatrix.render(variant(size), content = { Shell(state) }) {
                    // At the start the focus waits at the pane, so on a wide window the rail comes round at the end.
                    val expected = home + if (size == ScreenshotSize.EXPANDED) rail else dock
                    assertEquals(expected, walkByTab(), "$size, managing: $managing")
                }
            }
        }
    }

    @Test
    fun anEmptyHomeIsWalked() = ScreenshotMatrix.render(variant(ScreenshotSize.COMPACT), content = { Shell(ShellSamples.empty) }) {
        assertEquals(listOf(HomeTags.IMPORT, HomeTags.DEMO, HomeTags.SETTINGS, HomeTags.ABOUT, ContextTags.HOME), walkByTab())
    }

    /** The places of the rail, which are Home's, at every width; a place without a cluster has no key. */
    @Test
    fun ctrlAndADigitOpenTheClusterInThatPlace() {
        for (size in ScreenshotSize.entries) {
            intents.clear()
            ScreenshotMatrix.render(variant(size), content = { Shell(ShellSamples.members) }) {
                listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Nine).forEach { press(it, ctrl = true) }
                press(Key.One)
                assertEquals(listOf(AppKey.CLUSTER_1, AppKey.CLUSTER_2, AppKey.CLUSTER_3, AppKey.BACK), keys.available)
            }
            assertEquals<List<ShellIntent>>(ShellSamples.rows.map { ShellIntent.OpenCluster(it.badge.id) }, intents, "$size")
        }
    }

    /** On Home with nothing open Esc does nothing, so it is not offered. */
    @Test
    fun escIsOfferedOnlyWhereItGoesBack() = phone({ Shell(ShellSamples.home) }) {
        assertEquals(false, AppKey.BACK in keys.available)
        press(Key.Escape)
        assertEquals(emptyList(), intents)
    }

    /**
     * The question before a removal: no key answers it by itself, Esc cancels, and Remove is reached by Tab and pressed like
     * any button. The focus is back on the row's Remove after a Cancel.
     */
    @Test
    fun theRemovalQuestionByKeyboard() {
        var state by mutableStateOf(ShellSamples.managing)
        val onIntent: (ShellIntent) -> Unit = { intent ->
            intents += intent
            when (intent) {
                is ShellIntent.RequestRemoval -> state = state.copy(confirmRemoval = state.clusters.first { it.badge.id == intent.id })
                ShellIntent.CancelRemoval -> state = state.copy(confirmRemoval = null)
                else -> Unit
            }
        }
        ScreenshotMatrix.render(variant(ScreenshotSize.MEDIUM), content = { ShellScreen(state, onIntent, keys = keys) }) {
            val remove = HomeTags.remove(rows[1])
            while (focusedControl() != remove) press(Key.Tab)
            press(Key.Enter)
            intents.clear()
            press(Key.Enter)
            press(Key.Spacebar)
            AppKey.entries.filter { it != AppKey.BACK }.forEach { press(it.key, ctrl = it.ctrl) }
            assertEquals(emptyList(), intents)
            assertEquals(listOf(AppKey.BACK), keys.available)
            assertEquals(listOf("Close", "Cancel", HomeTags.CONFIRM_REMOVAL), walkByTab())
            assertEquals(listOf(HomeTags.CONFIRM_REMOVAL, "Cancel", "Close").toSet(), walkByTab(back = true).toSet())
            press(Key.Escape)
            assertEquals(listOf<ShellIntent>(ShellIntent.CancelRemoval), intents)
            assertEquals(remove, focusedControl())
        }
    }

    /** Coming back to Home, the focus is on the row it was left by, and not on the rail's copy of it. */
    @Test
    fun theFocusComesBackToTheRowHomeWasLeftBy() {
        var state by mutableStateOf(ShellSamples.home)
        val onIntent: (ShellIntent) -> Unit = { intent ->
            when (intent) {
                is ShellIntent.OpenCluster -> state = state.copy(stack = DrillStack(Route.Members(intent.id)))
                ShellIntent.Back -> state = state.copy(stack = DrillStack(Route.Home))
                else -> Unit
            }
        }
        for (size in listOf(ScreenshotSize.COMPACT, ScreenshotSize.EXPANDED)) {
            ScreenshotMatrix.render(variant(size), content = { ShellScreen(state, onIntent) { Text("list") } }) {
                val row = HomeTags.cluster(rows[1])
                while (focusedControl() != row) press(Key.Tab)
                press(Key.Enter)
                onNodeWithText("list").assertExists()
                assertEquals(null, focusedControl())
                press(Key.Escape)
                assertEquals(row, focusedControl(), "$size")
            }
        }
    }

    /** Back from the import, the focus is on what opened it: the dock's or the rail's Add cluster, or an empty Home's button. */
    @Test
    fun theFocusComesBackToAddCluster() {
        for (start in listOf(ShellSamples.home, ShellSamples.empty)) {
            var state by mutableStateOf(start)
            val onIntent: (ShellIntent) -> Unit = { intent ->
                when (intent) {
                    ShellIntent.AddCluster -> state = state.copy(stack = DrillStack(Route.Home).push(Route.AddCluster))
                    ShellIntent.Back -> state = state.copy(stack = DrillStack(Route.Home))
                    else -> Unit
                }
            }
            // The normal windows, and short ones, where the empty Home has no button of its own.
            for ((size, height) in listOf(ScreenshotSize.COMPACT, ScreenshotSize.EXPANDED).flatMap { listOf(it to it.height, it to 300) }) {
                val add = if (start.clusters.isEmpty() && height > 300) HomeTags.IMPORT else ContextTags.ADD
                ScreenshotMatrix.render(variant(size), height, windowed = true, content = {
                    ShellScreen(state, onIntent) { Text("import") }
                }) {
                    while (focusedControl() != add) press(Key.Tab)
                    press(Key.Enter)
                    onNodeWithText("import").assertExists()
                    onNodeWithTag(add).assertDoesNotExist()
                    press(Key.Escape)
                    assertEquals(add, focusedControl(), "$size, $height")
                }
            }
        }
    }

    @Test
    fun aboutIsWalkedInReadingOrder() {
        for (size in ScreenshotSize.entries) {
            ScreenshotMatrix.render(variant(size), content = { AboutScreen(AboutState("1.0.0"), {}) }) {
                assertEquals(listOf(AboutTags.BACK) + WebLink.entries.map(AboutTags::link) + AboutTags.LICENCES, walkByTab(), "$size")
                // The row with the focus is scrolled into view.
                while (focusedControl() != AboutTags.LICENCES) press(Key.Tab)
                onNodeWithTag(AboutTags.LICENCES).assertIsDisplayed()
            }
        }
    }

    /** The lock: its button and nothing else, and no key of the app does anything. */
    @Test
    fun theLockScreenAnswersItsButtonAlone() {
        val asked = mutableListOf<LockIntent>()
        ScreenshotMatrix.render(variant(ScreenshotSize.COMPACT), content = { LockScreen(LockScreenState(), asked::add) }) {
            AppKey.entries.forEach { press(it.key, ctrl = it.ctrl) }
            assertEquals(emptyList(), asked)
            press(Key.Tab)
            assertEquals(LockTags.UNLOCK, focusedControl())
            AppKey.entries.forEach { press(it.key, ctrl = it.ctrl) }
            assertEquals(emptyList(), asked)
            press(Key.Enter)
            assertEquals(listOf<LockIntent>(LockIntent.Unlock), asked)
        }
        phone({ LockScreen(LockScreenState(failure = LockFailure.KEY_INVALIDATED), {}) }) {
            assertEquals(listOf(LockTags.UNLOCK, LockTags.RESET_VAULT), walkByTab())
        }
    }

    /** Home asked for by name is no way back: it starts at its title, not at the row it was left by. */
    @Test
    fun homeOpenedByItsButtonStartsAnew() {
        var state by mutableStateOf(ShellSamples.home)
        val onIntent: (ShellIntent) -> Unit = { intent ->
            when (intent) {
                is ShellIntent.OpenCluster -> state = state.copy(stack = DrillStack(Route.Members(intent.id)))
                ShellIntent.GoHome -> state = state.copy(stack = DrillStack(Route.Home))
                else -> Unit
            }
        }
        ScreenshotMatrix.render(variant(ScreenshotSize.EXPANDED), content = { ShellScreen(state, onIntent) { Text("list") } }) {
            while (focusedControl() != HomeTags.cluster(rows[1])) press(Key.Tab)
            press(Key.Enter)
            while (focusedControl() != ContextTags.HOME) press(Key.Tab)
            press(Key.Enter)
            onNodeWithTag(HomeTags.cluster(rows[1])).assertExists()
            assertEquals("Clusters", focusedControl(), "the title")
        }
    }

    /** What is saved of the focus names a cluster by its id, in Home's rows and in the rail. */
    @Test
    fun noNameOfAClusterIsSavedWithTheFocus() {
        val name = "garage-admin"
        for (place in listOf(HomeTags.cluster(name), HomeTags.remove(name), ContextTags.railCluster(name))) {
            val state = if (place == HomeTags.remove(name)) ShellSamples.managing else ShellSamples.home
            runDesktopComposeUiTest(width = 1280, height = 800) {
                val tester = RecreationTester(this)
                tester.setContent {
                    val memory = rememberFocusMemory()
                    PoctosTheme {
                        ProvideLayoutClass(LayoutClass.EXPANDED) {
                            ShellScreen(state, {}, keys = remember(memory) { ScreenKeys(memory = memory) }) { Text("list") }
                        }
                    }
                }
                while (focusedControl() != place) press(Key.Tab)
                val saved = tester.savedText()
                assertTrue("garage" in saved, "the place is not saved at all: $saved")
                assertFalse(name in saved, "$place: $saved")
            }
        }
    }
}
