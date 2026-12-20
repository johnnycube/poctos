package io.github.johnnycube.poctos.ui.write

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.chips.DestructiveButton
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.WayOutAndAct
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.testing.FakeInsets
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.press
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The button that acts never comes to stand where the way out was, nor the way out where it was: a finger on its way to
 * one of them must not press the other because the sheet moved meanwhile.
 */
class AnswerPlacesTest {
    private class Window(val size: ScreenshotSize, val width: Int, val height: Int)

    private val windows = listOf(
        Window(ScreenshotSize.COMPACT, 320, 640),
        Window(ScreenshotSize.COMPACT, 411, 860),
        Window(ScreenshotSize.COMPACT, 411, 430),
        Window(ScreenshotSize.MEDIUM, 780, 360),
        Window(ScreenshotSize.MEDIUM, 640, 800),
        Window(ScreenshotSize.EXPANDED, 923, 411),
        Window(ScreenshotSize.EXPANDED, 1280, 800),
    )
    private val scales = listOf(0.85f, 1f, 1.3f, 1.5f, 2f)

    private fun variant(size: ScreenshotSize) = ScreenshotVariant(size, ScreenshotTheme.DARK)

    private fun placement(size: ScreenshotSize) = OverlayPlacement.forPalette(
        when (size) {
            ScreenshotSize.COMPACT -> LayoutClass.COMPACT
            ScreenshotSize.MEDIUM -> LayoutClass.MEDIUM
            else -> LayoutClass.EXPANDED
        },
    )

    /** Whole, also where the sheet cuts it off: a scroll can bring it into sight. */
    private val SemanticsNode.place: Rect get() = Rect(positionInRoot, Size(size.width.toFloat(), size.height.toFloat()))

    private fun DesktopComposeUiTest.place(label: String): Rect =
        onNode(hasText(label, substring = true) and hasClickAction()).fetchSemanticsNode().place

    private fun assertApart(where: String, places: List<Pair<Rect, Rect>>) {
        assertTrue(places.distinct().size >= 3, "$where: the answers hardly moved, which proves nothing: ${places.distinct()}")
        places.forEach { (out, _) ->
            places.forEach { (_, act) -> assertTrue(!out.overlaps(act), "$where: the way out at $out, the act at $act") }
        }
    }

    @Test
    fun theButtonOfAWriteNeverStandsWhereKeepRunningWas() {
        for (window in windows) {
            for (scale in scales) {
                for (host in listOf("w1", HOST, LONG_HOST)) {
                    var keyboard by mutableIntStateOf(0)
                    ScreenshotMatrix.render(
                        variant(window.size),
                        window.height,
                        window.width,
                        scale,
                        windowed = true,
                        content = {
                            FakeInsets(keyboard = keyboard) {
                                Overlay("Reboot machine", placement(window.size), onDismiss = {}, heightFraction = 0.9f) {
                                    Column(Modifier.padding(20.dp)) {
                                        Text("Its pods stop and it restarts; it is usually back in a few minutes.")
                                        plan(hostname = host).let { WriteConfirmation(it, typedFor(it), OUT, {}, {}) }
                                    }
                                }
                            }
                        },
                    ) {
                        val places = (0..window.height * 3 / 4 step 20).map {
                            keyboard = it
                            waitForIdle()
                            onNodeWithTag(TYPED_FIELD_TAG).performSemanticsAction(SemanticsActions.RequestFocus)
                            waitForIdle()
                            place(OUT) to place("Reboot")
                        }
                        assertApart("$host in ${window.width} x ${window.height} at $scale", places)
                    }
                }
            }
        }
    }

    /** The question before a cluster is removed has the same two columns, at every height of the window. */
    @Test
    fun theOtherQuestionsKeepTheirPlacesToo() {
        for (window in windows) {
            for (scale in scales) {
                var top by mutableIntStateOf(0)
                ScreenshotMatrix.render(
                    variant(window.size),
                    window.height,
                    window.width,
                    scale,
                    content = {
                        Box(Modifier.fillMaxSize().offset(y = top.dp)) {
                            WayOutAndAct(
                                out = { TextAction("Cancel", {}) },
                                act = { DestructiveButton({}) { Text("Remove this cluster") } },
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                        }
                    },
                ) {
                    val places = (0..window.height step 20).map {
                        top = it
                        waitForIdle()
                        place("Cancel") to place("Remove")
                    }
                    assertApart("${window.width} at $scale", places)
                }
            }
        }
    }

    /** With the keyboard open the name, what is typed and the whole button are in sight on a phone held upright. */
    @Test
    fun theWholeNameStandsOnTheButtonAtTwiceTheFontSize() = ScreenshotMatrix.render(
        variant(ScreenshotSize.COMPACT),
        860,
        411,
        2f,
        windowed = true,
        content = {
            FakeInsets(keyboard = 300) {
                Overlay("Reboot machine", OverlayPlacement.BOTTOM_SHEET, onDismiss = {}, heightFraction = 0.9f) {
                    Column(Modifier.padding(20.dp)) {
                        repeat(8) { Text("It is usually back in a few minutes.") }
                        plan(hostname = HOST).let { WriteConfirmation(it, typedFor(it), OUT, {}, {}) }
                    }
                }
            }
        },
    ) {
        onNodeWithTag(TYPED_FIELD_TAG).performSemanticsAction(SemanticsActions.RequestFocus)
        waitForIdle()
        val field = onNodeWithTag(TYPED_FIELD_TAG).fetchSemanticsNode()
        val act = onNode(hasText("Reboot $HOST") and hasClickAction()).fetchSemanticsNode()
        assertEquals(field.place, field.boundsInRoot, "the field is cut off")
        assertEquals(act.place, act.boundsInRoot, "the button is cut off")
        assertTrue(act.place.top >= field.place.bottom, "the button stands beside the field")
        assertTrue(act.place.bottom <= 560f)
    }

    /** The last of it: a button that has just arrived under a finger takes no press, but a key and a screen reader's do. */
    @Test
    fun aFingerPressesOnlyWhereTheButtonStood() {
        var top by mutableIntStateOf(0)
        var pressed = 0
        ScreenshotMatrix.render(
            variant(ScreenshotSize.COMPACT),
            content = {
                Box(Modifier.fillMaxSize().offset(y = top.dp)) {
                    DestructiveButton({ pressed++ }, Modifier.testTag("act")) { Text("Reboot") }
                }
            },
        ) {
            mainClock.autoAdvance = false
            mainClock.advanceTimeBy(1_000)
            fun tap() {
                val at: Offset = onNodeWithTag("act").fetchSemanticsNode().boundsInRoot.center
                onRoot().performTouchInput { click(at) }
                mainClock.advanceTimeBy(50)
            }
            tap()
            assertEquals(1, pressed)
            top = 200
            mainClock.advanceTimeBy(50)
            tap()
            assertEquals(1, pressed, "it had just arrived")
            onNodeWithTag("act").performSemanticsAction(SemanticsActions.OnClick)
            assertEquals(2, pressed, "a screen reader presses what it is on")
            onNodeWithTag("act").performSemanticsAction(SemanticsActions.RequestFocus)
            press(Key.Enter)
            assertEquals(3, pressed, "a key presses what has the focus")
            mainClock.advanceTimeBy(400)
            tap()
            assertEquals(4, pressed)
        }
    }

    private companion object {
        const val OUT = "Keep running"
        const val HOST = "talos-worker-2"
        const val LONG_HOST = "rack-07-position-12-control-plane-1.frankfurt.example.invalid"
    }
}
