package io.github.johnnycube.poctos.feature.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockIntent
import io.github.johnnycube.poctos.feature.shell.lock.LockScreen
import io.github.johnnycube.poctos.feature.shell.lock.LockScreenState
import io.github.johnnycube.poctos.feature.shell.lock.LockTags
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The lock screen offers the one next step that can work: unlock, or after a changed device lock, reset the vault. */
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
    fun `an invalidated key offers the reset instead of another unlock`() {
        val intents = mutableListOf<LockIntent>()
        val state = LockScreenState(failure = LockFailure.KEY_INVALIDATED)
        ScreenshotMatrix.render(compact, content = { LockScreen(state, intents::add) }) {
            onNodeWithTag(LockTags.UNLOCK).assertDoesNotExist()
            // A finger presses it only once it stood there for a moment.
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

    /** The reset comes where Unlock was: the second tap of a quick pair on that must not remove every cluster. */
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
}
