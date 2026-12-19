package io.github.johnnycube.poctos.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.chips.opensBeside
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.layout.ScrollAwayHeader
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.spoken.ANNOUNCEMENT_TAG
import io.github.johnnycube.poctos.ui.spoken.AnnouncerHost
import io.github.johnnycube.poctos.ui.spoken.rememberAnnouncer
import io.github.johnnycube.poctos.ui.status.StatusBadge
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the shared components give a screen reader to say, as far as the semantics tell it. */
@OptIn(ExperimentalTestApi::class)
class SpokenTest {
    private fun render(
        height: Int = 600,
        fontScale: Float = 1f,
        windowed: Boolean = false,
        content: @Composable () -> Unit,
        block: DesktopComposeUiTest.() -> Unit,
    ) = ScreenshotMatrix.render(
        ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK),
        height = height,
        fontScale = fontScale,
        windowed = windowed,
        content = { content() },
        block = block,
    )

    private fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }

    private fun SemanticsNode.name(): String? =
        config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            ?: config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }

    /** The scrim takes a tap to close, which the close button and Back offer a screen reader by name. */
    @Test
    fun nothingBesideASheetIsUnnamed() = render(content = {
        Box(Modifier.fillMaxSize()) {
            TextButton({}) { Text("behind") }
            Overlay("Question", OverlayPlacement.BOTTOM_SHEET, onDismiss = {}) { Text("Answer") }
        }
    }) {
        val clickable = onRoot().fetchSemanticsNode().all().filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
        assertTrue(clickable.isNotEmpty())
        assertEquals(emptyList(), clickable.filter { it.name().isNullOrBlank() })
    }

    /** "Ready" is the text; with a reason, which is the text then, the state is said beside it. */
    @Test
    fun aBadgeSaysItsStateOnce() = render(content = {
        Column {
            StatusBadge(HealthState.HEALTHY, modifier = Modifier.testTag("plain"))
            StatusBadge(HealthState.FAILED, reason = "no route", modifier = Modifier.testTag("reason"))
        }
    }) {
        assertNull(onNodeWithTag("plain").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
        assertTrue(onNodeWithTag("reason").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription) != null)
    }

    /** `selected` on a button is a switch to Android: "double-tap to toggle" on a row that opens a screen. */
    @Test
    fun aRowThatOpensIsNoToggle() = render(content = {
        TextButton({}, Modifier.testTag("row").opensBeside(true)) { Text("machine") }
    }) {
        val config = onNodeWithTag("row").fetchSemanticsNode().config
        assertNull(config.getOrNull(SemanticsProperties.Selected))
        assertEquals("Open", config.getOrNull(SemanticsProperties.StateDescription))
    }

    /** Two buttons with one tooltip are told apart by what they say. */
    @Test
    fun aButtonSaysMoreThanItsTooltip() = render(content = {
        IconAction(PoctosIcons.Refresh, "Refresh", {}, Modifier.testTag("button"), spoken = "Refresh the disks")
    }) {
        assertEquals("Refresh the disks", onNodeWithTag("button").fetchSemanticsNode().name())
        assertNull(onNodeWithTag("button").fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.label)
    }

    @Test
    fun anAnnouncementIsPoliteAndGoes() {
        var say: (String) -> Unit = {}
        render(content = {
            val announcer = rememberAnnouncer()
            say = announcer::say
            AnnouncerHost(announcer)
        }) {
            assertEquals(0, onAllNodesWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNodes().size)
            mainClock.autoAdvance = false
            runOnIdle { say("Refreshed") }
            mainClock.advanceTimeBy(500)
            val node = onNodeWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNode()
            assertEquals("Refreshed", node.name())
            assertEquals(LiveRegionMode.Polite, node.config.getOrNull(SemanticsProperties.LiveRegion))
            mainClock.advanceTimeBy(10_000)
            assertEquals(0, onAllNodesWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNodes().size)
        }
    }

    /** The same sentence again is a new one: a screen reader says what comes, and nothing of what stays. */
    @Test
    fun theSameSentenceComesAgainWhenItIsSaidAgain() {
        var say: (String) -> Unit = {}
        render(content = {
            val announcer = rememberAnnouncer()
            say = announcer::say
            AnnouncerHost(announcer)
        }) {
            mainClock.autoAdvance = false
            runOnIdle { say("Refreshed") }
            mainClock.advanceTimeBy(2_000)
            val first = onNodeWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNode().id
            runOnIdle { say("Refreshed") }
            mainClock.advanceTimeBy(2_000)
            assertNotEquals(first, onNodeWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNode().id)
            mainClock.advanceTimeBy(2_000)
            assertEquals(0, onAllNodesWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNodes().size)
        }
    }

    /** In a short window the header makes room: the content gets the whole height. */
    @Test
    fun aHeaderScrollsAwayOnlyInAShortWindow() {
        for (height in listOf(360, 860)) {
            render(height = height, fontScale = 2f, windowed = true, content = {
                ScrollAwayHeader(header = { Text("Title", Modifier.height(200.dp)) }) {
                    Box(Modifier.fillMaxSize().testTag("content")) { Text("row") }
                }
            }) {
                onNodeWithText("Title").assertIsDisplayed()
                val content = onNodeWithTag("content").fetchSemanticsNode().size.height
                if (height == 360) {
                    assertTrue(content > 250, "$content")
                    onNodeWithTag("content").performScrollTo()
                } else {
                    assertEquals(660, content)
                }
            }
        }
    }

    /** A screen reader draws its own mark: the ring is for who moves the focus with keys. */
    @Test
    fun theRingShowsOnlyInKeyboardMode() {
        val touch = object : InputModeManager {
            override val inputMode: InputMode = InputMode.Touch

            override fun requestInputMode(inputMode: InputMode): Boolean = false
        }
        for (keyboard in listOf(true, false)) {
            render(height = 200, content = {
                val modes = if (keyboard) LocalInputModeManager.current else touch
                CompositionLocalProvider(LocalInputModeManager provides modes) {
                    Box(Modifier.padding(20.dp).testTag("place").size(60.dp).focusRing(Color.Red, RectangleShape).focusable())
                }
            }) {
                fun pixels() = onRoot().captureToImage().toPixelMap().buffer
                val before = pixels()
                onNodeWithTag("place").performSemanticsAction(SemanticsActions.RequestFocus)
                waitForIdle()
                onNodeWithTag("place").assertIsFocused()
                assertEquals(keyboard, !before.contentEquals(pixels()), "keyboard: $keyboard")
            }
        }
    }
}
