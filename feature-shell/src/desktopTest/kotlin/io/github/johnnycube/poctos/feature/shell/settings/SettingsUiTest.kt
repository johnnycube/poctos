package io.github.johnnycube.poctos.feature.shell.settings

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.press
import io.github.johnnycube.poctos.ui.testing.walkByTab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
    private val isRadio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
    private val isHeading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
    private val isGroup = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

    /** At twice the font size on a 320 dp phone too. */
    @Test
    fun theSizeOfRowsAndKeysIsARadioGroupThatSaysWhatEachChoiceMeans() {
        for ((width, scale) in listOf(400 to 1f, 320 to 2f)) {
            val intents = mutableListOf<SettingsIntent>()
            ScreenshotMatrix.render(compact, width = width, fontScale = scale, content = {
                SettingsScreen(SettingsState(), intents::add)
            }) {
                val heading = onNode(hasText("Rows and keys") and isHeading).getUnclippedBoundsInRoot()
                val group = onNodeWithTag(SettingsTags.ROW_SIZE_GROUP).assert(isGroup)
                group.onChildren().assertCountEquals(RowSize.entries.size).assertAll(isRadio)
                assertTrue(heading.bottom <= group.getUnclippedBoundsInRoot().top, "the heading comes first")
                onNodeWithTag(SettingsTags.rowSize(RowSize.COMPACT)).performScrollTo().assertIsSelected()
                    .assert(hasText("Compact")).assert(hasText("More lines on the screen. The default")).assertHeightIsAtLeast(48.dp)
                onNodeWithTag(SettingsTags.rowSize(RowSize.LARGE)).performScrollTo().assertIsNotSelected()
                    .assert(hasText("Large")).assert(hasText("Every row and key you can tap is at least 48 dp high"))
                    .assertHeightIsAtLeast(48.dp).performClick()
                onNodeWithTag(SettingsTags.BACK).performScrollTo().performClick()
            }
            assertEquals(listOf(SettingsIntent.SetRowSize(RowSize.LARGE), SettingsIntent.Back), intents.toList(), "at $scale")
        }
    }

    /** Tab reaches the arrow and both choices, and the space bar and Enter choose the one with the focus. */
    @Test
    fun aKeyboardReachesAndChooses() {
        val intents = mutableListOf<SettingsIntent>()
        ScreenshotMatrix.render(compact, content = { SettingsScreen(SettingsState(), intents::add) }) {
            val choices = listOf(SettingsTags.rowSize(RowSize.COMPACT), SettingsTags.rowSize(RowSize.LARGE))
            assertEquals(listOf(SettingsTags.BACK) + choices, walkByTab())
            press(Key.Tab)
            press(Key.Tab)
            onNodeWithTag(choices.last()).assertIsFocused()
            press(Key.Spacebar)
            press(Key.Enter)
        }
        assertEquals(List<SettingsIntent>(2) { SettingsIntent.SetRowSize(RowSize.LARGE) }, intents.toList())
    }

    @Test
    fun aChoiceThatWasNotSavedSaysSoPolitely() {
        val state = SettingsState(notSaved = TalosFailure.Unexpected("The settings could not be saved on this device"))
        ScreenshotMatrix.render(compact, content = { SettingsScreen(state, {}) }) {
            onNodeWithTag(SettingsTags.NOTICE)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            onNodeWithText("could not be saved", substring = true).assertExists()
        }
    }
}
