package io.github.johnnycube.poctos.ui.overlay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
                phone,
                860,
                411,
                1f,
                windowed = true,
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
                phone,
                860,
                411,
                1f,
                windowed = true,
                content = {
                    FakeInsets(keyboard = keyboard) {
                        Column {
                            Box(Modifier.weight(1f)) {
                                Overlay("Reboot machine", OverlayPlacement.BOTTOM_SHEET, {
                                }, Modifier.testTag(SHEET), heightFraction = 0.9f) {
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

    private fun DesktopComposeUiTest.answer(): Rect = onNodeWithTag(ANSWER).fetchSemanticsNode().boundsInRoot

    private fun question(
        insets: @Composable (@Composable () -> Unit) -> Unit,
        clear: @Composable () -> WindowInsets,
        placement: OverlayPlacement = OverlayPlacement.BOTTOM_SHEET,
        height: Int = 860,
        block: DesktopComposeUiTest.() -> Unit,
    ) = ScreenshotMatrix.render(
        phone,
        height,
        411,
        1f,
        windowed = true,
        content = {
            insets {
                Overlay("Start over?", placement, {}, Modifier.testTag(SHEET), clear = clear()) {
                    Box(Modifier.fillMaxWidth().height(56.dp).testTag(ANSWER))
                }
            }
        },
        block = block,
    )

    private fun DesktopComposeUiTest.title() = onNodeWithText("Start over?").fetchSemanticsNode().boundsInRoot

    private val bars: @Composable () -> WindowInsets = { WindowInsets.systemBars.union(WindowInsets.displayCutout) }

    /** A question over the whole window reaches the window's edge, and its answers do not: there are the bar and the camera. */
    @Test
    fun aSheetKeepsItsAnswersOffTheBarAndTheCamera() {
        question({ FakeInsets(bar = 48, cutoutLeft = 40, content = it) }, bars) {
            assertEquals(860f, sheet().bottom)
            assertEquals(0f, sheet().left)
            assertEquals(860f - 48, answer().bottom)
            assertEquals(40f, answer().left)
        }
    }

    /** A pane ends above the bar already, so nothing is kept free without being asked for. */
    @Test
    fun aSheetInAPaneKeepsNoSecondDistance() {
        question({ FakeInsets(bar = 48, cutoutLeft = 40, content = it) }, { WindowInsets() }) {
            assertEquals(860f, answer().bottom)
            assertEquals(0f, answer().left)
        }
    }

    /** The keyboard covers the bar: its height is not added to the keyboard's. */
    @Test
    fun theBarIsNotAddedToTheKeyboard() {
        question({ FakeInsets(bar = 48, keyboard = 300, content = it) }, bars) {
            assertEquals(560f, answer().bottom)
        }
    }

    /** A dialog stands clear of them as a whole, and where little height is left it begins below the camera. */
    @Test
    fun aDialogStandsClearOfTheBarAndTheCamera() {
        question({ FakeInsets(bar = 48, cutoutTop = 60, content = it) }, bars, OverlayPlacement.DIALOG, height = 240) {
            assertTrue(title().top in 60f..80f, "${title()}")
            assertTrue(answer().bottom <= 240f - 48, "${answer()}")
        }
        question({ FakeInsets(bar = 48, cutoutTop = 60, content = it) }, bars, OverlayPlacement.DIALOG) {
            // As far down as without a camera, not further by its height.
            assertTrue(title().top in 860f * 0.12f..860f * 0.12f + 20f, "${title()}")
        }
    }

    /** The lower edges the sheet was drawn at, frame by frame; a wrong one that the next frame corrects is seen too. */
    private val drawnAt = mutableListOf<Float>()

    @Composable
    private fun WriteSheet(content: Dp) {
        var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Overlay(
            "Reboot machine",
            OverlayPlacement.BOTTOM_SHEET,
            {},
            Modifier.testTag(SHEET).onPlaced { place = it }.drawBehind {
                place?.let { drawnAt += it.positionInRoot().y + it.size.height }
            },
            heightFraction = 0.9f,
        ) { Box(Modifier.fillMaxWidth().height(content)) }
    }

    private fun aboveADock(dock: () -> Dp, keyboard: Int, content: @Composable () -> Unit, block: DesktopComposeUiTest.() -> Unit) {
        drawnAt.clear()
        ScreenshotMatrix.render(
            phone,
            860,
            411,
            1f,
            windowed = true,
            content = {
                FakeInsets(keyboard = keyboard) {
                    Column {
                        Box(Modifier.weight(1f)) { content() }
                        Box(Modifier.fillMaxWidth().height(dock()))
                    }
                }
            },
            block = block,
        )
    }

    @Test
    fun aSheetThatOpensOverAnOpenKeyboardIsDrawnInItsPlaceFromTheFirstFrame() {
        var open by mutableStateOf(false)
        aboveADock({ 80.dp }, keyboard = 300, content = { if (open) WriteSheet(200.dp) }) {
            repeat(2) {
                drawnAt.clear()
                open = true
                waitForIdle()
                assertEquals(setOf(560f), drawnAt.toSet(), "lower edges drawn")
                open = false
                waitForIdle()
            }
        }
    }

    @Test
    fun aSheetGrowsUpwardOverAnOpenKeyboard() {
        var height by mutableStateOf(60.dp)
        aboveADock({ 80.dp }, keyboard = 300, content = { WriteSheet(height) }) {
            val low = sheet()
            height = 260.dp
            waitForIdle()
            val grown = sheet()
            assertEquals(setOf(560f), drawnAt.toSet() + grown.bottom)
            assertEquals(low.top - 200f, grown.top)
        }
    }

    /** As when the text size changes: the keyboard covers the dock first, however high it is. */
    @Test
    fun anOpenSheetStaysOnTheKeyboardWhenTheDockChangesItsHeight() {
        var dock by mutableStateOf(80.dp)
        aboveADock({ dock }, keyboard = 300, content = { WriteSheet(200.dp) }) {
            for (height in listOf(140.dp, 0.dp, 340.dp, 80.dp)) {
                dock = height
                waitForIdle()
                assertEquals(860f - maxOf(300f, height.value), sheet().bottom, "dock $height")
            }
        }
    }

    private companion object {
        const val SHEET = "sheet"
        const val ANSWER = "answer"
    }
}
