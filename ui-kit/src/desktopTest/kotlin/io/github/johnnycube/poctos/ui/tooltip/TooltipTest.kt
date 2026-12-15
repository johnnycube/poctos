package io.github.johnnycube.poctos.ui.tooltip

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.KeyHost
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The words of an icon button, for a pointer and the keyboard, and only once for a screen reader. */
class TooltipTest {
    private var pressed = 0

    private fun button(block: DesktopComposeUiTest.() -> Unit) = ScreenshotMatrix.render(
        ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK),
        height = 300,
        content = {
            KeyHost(ScreenKeys()) {
                Box(Modifier.fillMaxSize().padding(80.dp)) {
                    IconAction(PoctosIcons.Refresh, "Refresh", { pressed++ }, Modifier.testTag(BUTTON))
                }
            }
        },
        block = block,
    )

    private fun DesktopComposeUiTest.tooltip() = onNodeWithTag(tooltipTag("Refresh"), useUnmergedTree = true)

    @Test
    fun aPointerAtRestShowsItAndLeavingTakesItAway() = button {
        onNodeWithTag(BUTTON).performMouseInput { moveTo(center) }
        tooltip().assertDoesNotExist()
        mainClock.advanceTimeBy(TOOLTIP_DELAY_MILLIS + 50)
        tooltip().assertExists()
        onNodeWithTag(BUTTON).performMouseInput { moveTo(Offset(-60f, -60f)) }
        waitForIdle()
        tooltip().assertDoesNotExist()
    }

    /** Also after a keyboard focus, until the button is pressed. */
    @Test
    fun aKeyboardFocusShowsItUntilThePress() = button {
        onRoot().performKeyInput { pressKey(Key.Tab) }
        mainClock.advanceTimeBy(TOOLTIP_DELAY_MILLIS + 50)
        tooltip().assertExists()
        onRoot().performKeyInput { pressKey(Key.Enter) }
        mainClock.advanceTimeBy(TOOLTIP_DELAY_MILLIS + 50)
        assertEquals(1, pressed)
        tooltip().assertDoesNotExist()
    }

    /** A screen reader hears the description once, and no action is added for the tooltip. */
    @Test
    fun aScreenReaderHearsItOnce() = button {
        onNodeWithTag(BUTTON).performMouseInput { moveTo(center) }
        mainClock.advanceTimeBy(TOOLTIP_DELAY_MILLIS + 50)
        tooltip().assertExists()
        assertEquals(1, onAllNodesWithContentDescription("Refresh", useUnmergedTree = true).fetchSemanticsNodes().size)
        onNodeWithText("Refresh").assertDoesNotExist()
        val config = onNodeWithTag(BUTTON).fetchSemanticsNode().config
        assertNull(config.getOrNull(SemanticsActions.OnLongClick))
        assertNull(config.getOrNull(SemanticsProperties.LiveRegion))
    }

    @Test
    fun aTouchShowsNone() = button {
        onNodeWithTag(BUTTON).performTouchInput { longClick() }
        mainClock.advanceTimeBy(TOOLTIP_DELAY_MILLIS + 50)
        tooltip().assertDoesNotExist()
    }

    /** Above the button, and below it at the top edge; never past the window's side. */
    @Test
    fun tooltipGoldens() {
        for ((name, place) in listOf("tooltip" to Alignment.Center, "tooltip-corner" to Alignment.TopEnd)) {
            ScreenshotMatrix.capture(
                name,
                height = 160,
                sizes = listOf(ScreenshotSize.COMPACT),
                themes = ScreenshotTheme.entries,
                interact = {
                    onNodeWithTag(BUTTON).performMouseInput { moveTo(center) }
                    mainClock.advanceTimeBy(TOOLTIP_DELAY_MILLIS + 50)
                },
            ) {
                KeyHost(ScreenKeys()) {
                    Box(Modifier.fillMaxSize()) {
                        Row(Modifier.align(place)) { IconAction(PoctosIcons.Refresh, "Refresh", {}, Modifier.testTag(BUTTON)) }
                    }
                }
            }
        }
    }

    private companion object {
        const val BUTTON = "button"
    }
}
