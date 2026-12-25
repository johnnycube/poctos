package io.github.johnnycube.poctos.feature.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreen
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreenState
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockIntent
import io.github.johnnycube.poctos.feature.shell.lock.LockScreen
import io.github.johnnycube.poctos.feature.shell.lock.LockScreenState
import io.github.johnnycube.poctos.feature.shell.lock.LockTags
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.press
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The lock screen offers unlock first, wherever it can help, and the reset below it when another unlock may not be enough. */
class LockScreenUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)

    @Test
    fun `unlock sends one intent and is disabled while the prompt is up`() {
        val intents = mutableListOf<LockIntent>()
        ScreenshotMatrix.render(compact, content = { LockScreen(LockScreenState(), intents::add) }) {
            onNodeWithTag(LockTags.UNLOCK).performClick()
            onNodeWithTag(LockTags.RESET_VAULT).assertDoesNotExist()
        }
        assertEquals(listOf<LockIntent>(LockIntent.Unlock), intents)
        ScreenshotMatrix.render(compact, content = { LockScreen(LockScreenState(unlocking = true), intents::add) }) {
            onNodeWithTag(LockTags.UNLOCK).assertIsNotEnabled()
        }
    }

    @Test
    fun `the reset stands below unlock, and only where it can help`() {
        (LockFailure.entries - LockFailure.SOFTWARE_KEYS).forEach { failure ->
            ScreenshotMatrix.render(compact, content = { LockScreen(LockScreenState(failure = failure), {}) }) {
                val unlock = onNodeWithTag(LockTags.UNLOCK).assertIsEnabled().fetchSemanticsNode().boundsInRoot
                if (failure in WITHOUT_RESET) {
                    onNodeWithTag(LockTags.RESET_VAULT).assertDoesNotExist()
                } else {
                    val reset = onNodeWithTag(LockTags.RESET_VAULT).assertIsEnabled().fetchSemanticsNode().boundsInRoot
                    assertTrue(reset.top >= unlock.bottom, "$failure")
                }
            }
        }
    }

    /** No try and no reset gives the device other hardware: the reason alone, and nothing to press or to hope for. */
    @Test
    fun `a device with software keys is told so and offered nothing`() {
        val state = LockScreenState(failure = LockFailure.SOFTWARE_KEYS, obscured = true)
        for ((width, height, scale) in listOf(Triple(400, 860, 1f), Triple(320, 640, 2f), Triple(780, 360, 2f))) {
            ScreenshotMatrix.render(compact, height, width, scale, content = { LockScreen(state, {}) }) {
                onNodeWithText(SOFTWARE_KEYS).assertExists()
                onNodeWithText("poctos cannot run on this device").assertExists()
                onNodeWithText("lock", substring = true).assertDoesNotExist()
                onNode(hasClickAction()).assertDoesNotExist()
                val reason = onNodeWithText(SOFTWARE_KEYS).performScrollTo().fetchSemanticsNode()
                assertTrue(reason.boundsInRoot.height >= reason.size.height, "whole at $width x $height, $scale")
            }
        }
    }

    /** Held sideways with large text the reason is longer than the window, and there is no button whose focus would scroll to it. */
    @Test
    fun `a keyboard reads the reason on the lock screen to its end`() =
        assertAKeyboardReadsTheReason { LockScreen(LockScreenState(failure = LockFailure.SOFTWARE_KEYS), {}) }

    @Test
    fun `a keyboard reads the reason on the database's screen to its end`() =
        assertAKeyboardReadsTheReason { DatabaseScreen(DatabaseScreenState(mayPass = false, softwareKeys = true), {}) }

    private fun assertAKeyboardReadsTheReason(screen: @Composable () -> Unit) =
        ScreenshotMatrix.render(compact, 360, 780, 2f, content = { screen() }) {
            assertTrue(onNodeWithText(SOFTWARE_KEYS).fetchSemanticsNode().run { boundsInRoot.height < size.height }, "cut at first")
            press(Key.Tab)
            press(Key.PageDown)
            press(Key.MoveEnd)
            assertTrue(onNodeWithText(SOFTWARE_KEYS).fetchSemanticsNode().run { positionInRoot.y + size.height <= 360 - 16 })
        }

    /** What scrolls cuts what is drawn past its edge, and the ring is drawn 4 dp outside the button, the last thing there. */
    @Test
    fun `the focus ring around the last button is whole`() {
        for ((failure, tag) in listOf(null to LockTags.UNLOCK, LockFailure.KEY_INVALIDATED to LockTags.RESET_VAULT)) {
            var accent = Color.Unspecified
            ScreenshotMatrix.render(compact, content = {
                accent = PoctosTheme.colors.accent
                LockScreen(LockScreenState(failure = failure), {})
            }) {
                while (onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) != true) press(Key.Tab)
                val button = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
                val pixels = onRoot().captureToImage().toPixelMap()
                assertEquals(accent, pixels[button.center.x.toInt(), button.top.toInt() - 3], "above $tag")
                assertEquals(accent, pixels[button.center.x.toInt(), button.bottom.toInt() + 2], "below $tag")
            }
        }
    }

    @Test
    fun `the reset is sent once it stood there for a moment`() {
        val intents = mutableListOf<LockIntent>()
        val state = LockScreenState(failure = LockFailure.KEY_INVALIDATED)
        ScreenshotMatrix.render(compact, content = { LockScreen(state, intents::add) }) {
            mainClock.advanceTimeBy(400)
            onNodeWithTag(LockTags.RESET_VAULT).performClick()
        }
        assertEquals(listOf<LockIntent>(LockIntent.ResetVault), intents)
    }

    /**
     * Android's prompt covers the ring, and one that turned behind it kept half a core busy. A test's clock never turns an
     * endless animation, so its shape tells: the still one is drawn three quarters round, a turning one begins as a dot.
     */
    @Test
    fun `the ring behind the prompt stands still`() =
        ScreenshotMatrix.render(compact, content = { LockScreen(LockScreenState(unlocking = true), {}) }) {
            val text = onNodeWithText("Waiting for the system prompt", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val centre = Offset(text.left - 10 - 9, text.center.y)
            val pixels = onRoot().captureToImage().toPixelMap()
            fun at(x: Int, y: Int) = pixels[(centre.x + x).toInt(), (centre.y + y).toInt()]
            val track = at(-6, -6)
            listOf(8 to 0, 0 to 8, -8 to 0).forEach { (x, y) -> assertNotEquals(track, at(x, y), "$x, $y") }
            assertEquals(at(0, 0), at(3, 3), "the middle is empty")
        }

    /** The message moves the buttons, so the reset can come where Unlock was: a second quick tap must not remove every cluster. */
    @Test
    fun `a second tap on unlock resets nothing`() {
        val intents = mutableListOf<LockIntent>()
        var state by mutableStateOf(LockScreenState())
        ScreenshotMatrix.render(compact, content = { LockScreen(state, intents::add) }) {
            mainClock.autoAdvance = false
            mainClock.advanceTimeBy(1_000)
            state = LockScreenState(failure = LockFailure.KEY_INVALIDATED)
            mainClock.advanceTimeBy(100)
            onNodeWithTag(LockTags.RESET_VAULT).performClick()
            mainClock.advanceTimeBy(100)
            assertEquals(emptyList(), intents)
            mainClock.advanceTimeBy(300)
            onNodeWithTag(LockTags.RESET_VAULT).performClick()
            mainClock.advanceTimeBy(100)
            assertEquals(listOf<LockIntent>(LockIntent.ResetVault), intents)
        }
    }

    private companion object {
        val WITHOUT_RESET = listOf(
            LockFailure.CANCELLED,
            LockFailure.NO_SCREEN_LOCK,
            LockFailure.TOO_MANY_TRIES,
            LockFailure.PROMPT_CLOSED,
            LockFailure.FILE_UNAVAILABLE,
        )

        const val SOFTWARE_KEYS =
            "This device keeps keys in software only. poctos needs secure hardware to protect your credentials, so it cannot run here."
    }
}
