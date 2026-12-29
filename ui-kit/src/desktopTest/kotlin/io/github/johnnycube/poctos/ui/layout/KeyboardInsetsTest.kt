package io.github.johnnycube.poctos.ui.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals

class KeyboardInsetsTest {
    /** As a sheet that slides in, or what is scrolled to: only what the keyboard takes is left out, not the part below the window. */
    @Test
    fun aPlaceThatEndsBelowTheWindowLeavesOutTheKeyboardAlone() {
        var keyboard by mutableIntStateOf(0)
        ScreenshotMatrix.render(
            ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK),
            height = 860,
            width = 411,
            windowed = true,
            content = {
                FakeInsets(keyboard = keyboard) {
                    Box(Modifier.offset(y = 100.dp).fillMaxSize().aboveKeyboard()) { Box(Modifier.fillMaxSize().testTag(INSIDE)) }
                }
            },
        ) {
            for (height in listOf(0, 300, 0)) {
                keyboard = height
                waitForIdle()
                assertEquals(860 - height, onNodeWithTag(INSIDE).fetchSemanticsNode().size.height, "keyboard $height")
            }
        }
    }

    private companion object {
        const val INSIDE = "inside"
    }
}
