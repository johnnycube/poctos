package io.github.johnnycube.poctos.feature.shell

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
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
            onNodeWithTag(LockTags.RESET_VAULT).performClick()
        }
        assertEquals(listOf<LockIntent>(LockIntent.ResetVault), intents)
    }
}
