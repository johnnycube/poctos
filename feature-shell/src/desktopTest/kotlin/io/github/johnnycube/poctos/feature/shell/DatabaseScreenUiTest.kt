package io.github.johnnycube.poctos.feature.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.johnnycube.poctos.feature.shell.database.DatabaseIntent
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreen
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreenState
import io.github.johnnycube.poctos.feature.shell.database.DatabaseTags
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.press
import io.github.johnnycube.poctos.ui.testing.walkByTab
import kotlin.test.Test
import kotlin.test.assertEquals

/** The screen of a database that does not open: what it offers, and that nothing is deleted by accident. */
class DatabaseScreenUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
    private val intents = mutableListOf<DatabaseIntent>()

    @Test
    fun `an error that may pass offers the next try and no way to delete anything`() =
        ScreenshotMatrix.render(compact, content = { DatabaseScreen(DatabaseScreenState(mayPass = true), intents::add) }) {
            onNodeWithTag(DatabaseTags.START_OVER).assertDoesNotExist()
            onNodeWithTag(DatabaseTags.TRY_AGAIN).performClick()
            assertEquals(listOf<DatabaseIntent>(DatabaseIntent.TryAgain), intents)
        }

    @Test
    fun `starting over needs a yes`() {
        var state by mutableStateOf(DatabaseScreenState(mayPass = false))
        ScreenshotMatrix.render(compact, content = { DatabaseScreen(state, intents::add) }) {
            assertEquals(listOf(DatabaseTags.TRY_AGAIN, DatabaseTags.START_OVER), walkByTab())
            onNodeWithTag(DatabaseTags.START_OVER).performClick()
            assertEquals(listOf<DatabaseIntent>(DatabaseIntent.AskToStartOver), intents)
            intents.clear()
            state = state.copy(asking = true)
            waitForIdle()
            press(Key.Enter)
            assertEquals(emptyList(), intents, "no key answers it by itself")
            press(Key.Escape)
            assertEquals(listOf<DatabaseIntent>(DatabaseIntent.KeepAll), intents)
            intents.clear()
            onNodeWithText("Cancel").performClick()
            assertEquals(listOf<DatabaseIntent>(DatabaseIntent.KeepAll), intents)
            intents.clear()
            mainClock.advanceTimeBy(400)
            onNodeWithTag(DatabaseTags.CONFIRM_START_OVER).performClick()
            assertEquals(listOf<DatabaseIntent>(DatabaseIntent.StartOver), intents)
        }
    }

    @Test
    fun `the question does not stand over a running try`() {
        val asking = DatabaseScreenState(mayPass = false, asking = true)
        for (state in listOf(asking.copy(opening = true), asking.copy(mayPass = true), asking.copy(mayPass = null))) {
            ScreenshotMatrix.render(compact, content = { DatabaseScreen(state, intents::add) }) {
                onNodeWithTag(DatabaseTags.CONFIRM_START_OVER).assertDoesNotExist()
            }
        }
    }

    @Test
    fun `while the next try runs both buttons wait and the message stays`() =
        ScreenshotMatrix.render(compact, content = { DatabaseScreen(DatabaseScreenState(mayPass = false, opening = true), intents::add) }) {
            onNodeWithTag(DatabaseTags.TRY_AGAIN).performClick()
            onNodeWithTag(DatabaseTags.START_OVER).assertIsNotEnabled()
            assertEquals(emptyList(), intents)
            onNodeWithText("The cluster list did not open").assertExists()
        }

    @Test
    fun `opening is named only when it takes long`() {
        var shown by mutableStateOf(false)
        ScreenshotMatrix.render(compact, content = { if (shown) DatabaseScreen(DatabaseScreenState(opening = true), intents::add) }) {
            mainClock.autoAdvance = false
            shown = true
            mainClock.advanceTimeBy(300)
            onNodeWithText("Opening the cluster list").assertDoesNotExist()
            mainClock.advanceTimeBy(400)
            onNodeWithText("Opening the cluster list").assertExists()
        }
    }

    @Test
    fun `home says that the list was lost until ok`() {
        val said = mutableListOf<ShellIntent>()
        for (state in listOf(ShellSamples.empty, ShellSamples.home)) {
            ScreenshotMatrix.render(compact, content = { ShellScreen(state, said::add) }) {
                onNodeWithTag(HomeTags.LIST_LOST).assertDoesNotExist()
            }
            ScreenshotMatrix.render(compact, content = { ShellScreen(state.copy(listLost = true), said::add) }) {
                onNodeWithTag(HomeTags.LIST_LOST).assertExists()
                onNodeWithTag(HomeTags.LIST_LOST_OK).performClick()
            }
        }
        assertEquals<List<ShellIntent>>(List(2) { ShellIntent.AcknowledgeListLoss }, said)
    }
}
