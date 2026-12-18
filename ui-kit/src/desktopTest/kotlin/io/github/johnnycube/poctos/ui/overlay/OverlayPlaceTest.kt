package io.github.johnnycube.poctos.ui.overlay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals

/** An open sheet stays at the bottom of its room, whole, when its content or the on-screen keyboard changes. */
class OverlayPlaceTest {
    private val phone = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)

    /** Whole, also where something cuts it off. */
    private fun DesktopComposeUiTest.sheet(): Rect = onNodeWithTag(SHEET).fetchSemanticsNode().let {
        Rect(it.positionInRoot, Size(it.size.width.toFloat(), it.size.height.toFloat()))
    }

    /** As the sheet of a write: "Preparing..." until the machine was asked, then all of it. */
    @Test
    fun aSheetWhoseContentGrowsGrowsUpward() {
        for (dock in listOf(0, 80)) {
            var ready by mutableStateOf(false)
            ScreenshotMatrix.render(
                phone, 860, 411, 1f, windowed = true,
                content = {
                    Column {
                        Box(Modifier.weight(1f)) {
                            Overlay("Reboot machine", OverlayPlacement.BOTTOM_SHEET, {}, Modifier.testTag(SHEET), heightFraction = 0.9f) {
                                if (ready) Box(Modifier.fillMaxWidth().height(400.dp)) else Text("Preparing")
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(dock.dp))
                    }
                },
            ) {
                repeat(3) {
                    ready = false
                    waitForIdle()
                    val low = sheet()
                    assertEquals(860f - dock, low.bottom, "preparing, dock $dock")
                    ready = true
                    waitForIdle()
                    val whole = sheet()
                    assertEquals(860f - dock, whole.bottom, "ready, dock $dock: $low became $whole")
                }
            }
        }
    }

    @Test
    fun anOpenSheetMovesWithTheKeyboard() {
        for (dock in listOf(0, 80)) {
            var keyboard by mutableIntStateOf(0)
            ScreenshotMatrix.render(
                phone, 860, 411, 1f, windowed = true,
                content = {
                    FakeInsets(keyboard = keyboard) {
                        Column {
                            Box(Modifier.weight(1f)) {
                                Overlay("Reboot machine", OverlayPlacement.BOTTOM_SHEET, {}, Modifier.testTag(SHEET), heightFraction = 0.9f) {
                                    Box(Modifier.fillMaxWidth().height(200.dp))
                                }
                            }
                            Box(Modifier.fillMaxWidth().height(dock.dp))
                        }
                    }
                },
            ) {
                for (height in listOf(0, 40, 120, 300, 0)) {
                    keyboard = height
                    waitForIdle()
                    assertEquals(860f - maxOf(dock, height), sheet().bottom, "keyboard $height, dock $dock")
                }
            }
        }
    }

    private companion object {
        const val SHEET = "sheet"
    }
}
