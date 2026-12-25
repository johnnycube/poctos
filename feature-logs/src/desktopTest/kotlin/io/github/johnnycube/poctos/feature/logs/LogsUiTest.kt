package io.github.johnnycube.poctos.feature.logs

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.LogPhase
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.clipboard.LocalTextCopier
import io.github.johnnycube.poctos.ui.clipboard.TextCopier
import io.github.johnnycube.poctos.ui.layout.LocalLargeRows
import io.github.johnnycube.poctos.ui.spoken.ANNOUNCEMENT_TAG
import io.github.johnnycube.poctos.ui.testing.LargeRows
import io.github.johnnycube.poctos.ui.testing.MarkingKeyboardPrivacy
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.Themed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LogsUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
    private val medium = ScreenshotVariant(ScreenshotSize.MEDIUM, ScreenshotTheme.DARK)

    /**
     * A lock removes the screen with its list, and the lines come back after the screen: a paused log stands where it was,
     * or at the oldest line left.
     */
    @Test
    fun aPausedLogKeepsItsPlaceThroughALock() = runDesktopComposeUiTest(width = 400, height = 860) {
        var present by mutableStateOf(true)
        var shown by mutableStateOf(LogSamples.kubelet.copy(following = false))
        val place = LogPlace()
        setContent { Themed(compact) { if (present) LogsScreen(shown, {}, { true }, place = place) } }
        onNodeWithTag(LOG_LIST_TAG).performTouchInput { swipeUp(startY = centerY + 150f, endY = centerY - 150f) }
        waitForIdle()
        fun top() = place.key!! to place.offset
        val before = top()
        assertTrue(before.first > 0)

        fun lock(rows: List<LogRow>) {
            present = false
            waitForIdle()
            shown = LogSamples.waiting
            present = true
            waitForIdle()
            shown = LogSamples.kubelet.copy(following = false, rows = rows)
            waitForIdle()
        }
        val rows = LogSamples.kubelet.rows
        lock(rows)
        assertEquals(before, top())
        onNodeWithTag(logRowTag(before.first)).assertExists()
        val left = rows.filter { it.key > before.first }
        lock(left)
        assertEquals(left.first().key to 0, top())
    }

    /** Scrolling back pauses at once, before the ViewModel answers; the pill follows again. */
    @Test
    fun scrollingBackPausesAndThePillFollowsAgain() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.kubelet, intents::add, { true }) }) {
            onNodeWithTag(FOLLOW_PILL_TAG).assertDoesNotExist()
            onNodeWithTag(LOG_LIST_TAG).performTouchInput { swipeDown() }
            waitForIdle()
            assertEquals(LogsIntent.Pause, intents.first())
            onNodeWithTag(FOLLOW_PILL_TAG).performClick()
            assertEquals(LogsIntent.Follow, intents.last())
        }
    }

    /** Follow and Wrap are chips a keyboard and a screen reader reach; each says whether it is on. */
    @Test
    fun theChipsPauseFollowAndWrap() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(medium, content = { LogsScreen(LogSamples.kubelet, intents::add, { true }) }) {
            onNodeWithTag(LogsTags.FOLLOW).assertIsSelected().performClick()
            // A line to a row on a medium window until the user chooses.
            onNodeWithTag(LogsTags.WRAP).assertIsNotSelected().performClick()
        }
        assertEquals(listOf(LogsIntent.Pause, LogsIntent.ToggleWrap(wrapping = false)), intents)
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.paused, intents::add, { true }) }) {
            onNodeWithTag(LogsTags.FOLLOW).assertIsNotSelected().performClick()
            onNodeWithTag(LogsTags.WRAP).assertIsSelected()
        }
        assertEquals(LogsIntent.Follow, intents.last())
    }

    /** Copy hands the lines shown to the sensitive copy, and the screen says what it took. */
    @Test
    fun copyGivesTheLinesShownToTheSensitiveCopy() {
        val intents = mutableListOf<LogsIntent>()
        val copied = mutableListOf<String>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.filtered, intents::add, copied::add) }) {
            onNodeWithTag(LogsTags.COPY).performClick()
        }
        val lines = LogSamples.filtered.rows.map { (it as LogRow.Line).line.text }
        assertEquals(listOf(lines.joinToString("\n")), copied)
        assertEquals(LogsIntent.Copied(lines.size, lines.size), intents.single())
    }

    @Test
    fun aTapOpensALineAndItsCopyIsSensitiveToo() {
        val intents = mutableListOf<LogsIntent>()
        val copied = mutableListOf<String>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.kernel, intents::add, { true }) }) {
            onNodeWithTag(logRowTag(0)).performClick()
        }
        assertEquals(0, (intents.single() as LogsIntent.OpenLine).row.key)
        val line = LogRow.Line(0, LogLine("kern: info: a line"))
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.kernel.copy(selected = line), intents::add, copied::add) }) {
            onNodeWithTag(LINE_SHEET_TAG).assertExists()
            onNodeWithText("Copy line").performClick()
        }
        assertEquals(listOf("kern: info: a line"), copied)
        assertEquals(LogsIntent.Copied(1, 1), intents.last())
    }

    /** A copy the platform refuses is not called copied: from the toolbar and from a line's sheet. */
    @Test
    fun aRefusedCopyIsReportedAsRefused() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.filtered, intents::add, { false }) }) {
            onNodeWithTag(LogsTags.COPY).performClick()
        }
        val lines = LogSamples.filtered.rows.size
        assertEquals(LogsIntent.Copied(lines, lines, refused = true), intents.single())

        val line = LogRow.Line(0, LogLine("kern: info: a line"))
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.kernel.copy(selected = line), intents::add, { false }) }) {
            onNodeWithText("Copy line").performClick()
        }
        assertEquals(LogsIntent.Copied(1, 1, refused = true), intents.last())
    }

    /**
     * The notice of a refused copy says that nothing was copied, and stays its ten seconds although no copy of the app is
     * on the clipboard: it speaks of none. Planted: the refused notice follows [WhenSensitiveCopyGone] as the other does.
     */
    @Test
    fun theNoticeOfARefusedCopyStaysItsTenSeconds() = runDesktopComposeUiTest(width = 400, height = 860) {
        val copier = object : TextCopier {
            override fun copy(text: String, sensitive: Boolean): Boolean = false

            override val sensitiveCopyHeld: StateFlow<Boolean> = MutableStateFlow(false)
        }
        val intents = mutableListOf<LogsIntent>()
        mainClock.autoAdvance = false
        setContent {
            Themed(compact) {
                CompositionLocalProvider(LocalTextCopier provides copier) {
                    LogsScreen(LogSamples.copyRefused, { intents += it }, { false })
                }
            }
        }
        mainClock.advanceTimeBy(9_900)
        onNodeWithTag(LogsTags.COPIED).assertTextContains("could not be copied", substring = true)
        onNodeWithTag(LogsTags.COPIED).assertTextContains("3000", substring = true)
        assertTrue(LogsIntent.CopiedSaid !in intents, "still shown after 9.9 seconds")
        mainClock.advanceTimeBy(200)
        assertTrue(LogsIntent.CopiedSaid in intents, "gone after 10 seconds")
    }

    /**
     * The line is selectable, and a selection's Copy goes to the clipboard the composition provides, never around
     * it: the app root provides its sensitive clipboard there, and the sheet is no platform window that would get the
     * platform's back. `LineSheetCopyTest` in app-android shows the copy flagged, marked and cleared at the lock.
     */
    @Test
    fun aSelectionInTheSheetCopiesThroughTheProvidedClipboard() = runDesktopComposeUiTest(width = 400, height = 860) {
        val line = LogRow.Line(0, LogLine("kern: info: token=abc"))
        val platform = RecordingClipboard()
        setContent {
            CompositionLocalProvider(LocalClipboard provides platform) {
                Themed(compact) { LogsScreen(LogSamples.kernel.copy(selected = line), {}, { true }) }
            }
        }
        val text = onNode(hasAnyAncestor(hasTestTag(LINE_SHEET_TAG)) and hasText("token=abc", substring = true))
        text.performTouchInput { doubleClick() }
        text.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.A)
                pressKey(Key.C)
            }
        }
        text.performTouchInput { longClick() }
        waitForIdle()
        assertTrue(platform.set > 0, "the selection's copy went through the provided clipboard")
    }

    private class RecordingClipboard : Clipboard {
        var set = 0

        override suspend fun getClipEntry(): ClipEntry? = null

        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            set++
        }
    }

    /** A stream that stopped keeps its lines under the banner; Follow again asks again. */
    @Test
    fun aStoppedStreamOffersToFollowAgain() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.broke, intents::add, { true }) }) {
            onNodeWithText("connection to the node broke", substring = true).assertExists()
            onNodeWithTag(logRowTag(39)).assertExists()
            onNodeWithText("Follow again").performClick()
        }
        assertEquals(LogsIntent.Retry, intents.single())
    }

    @Test
    fun aLocalNetworkRefusalOffersToGrantAccess() {
        val intents = mutableListOf<LogsIntent>()
        ScreenshotMatrix.render(compact, content = { LogsScreen(LogSamples.localNetwork, intents::add, { true }) }) {
            onNodeWithText("Grant access").performClick()
        }
        assertEquals(LogsIntent.Resolve, intents.single())
    }

    /**
     * A log without a line shows its activity for a while, and nothing in its place: it is opening, not known to be empty.
     * Once it has stayed quiet, the activity stops and it says it has no lines yet.
     */
    @Test
    fun aQuietLogStopsItsActivity() = runDesktopComposeUiTest(width = 400, height = 860) {
        mainClock.autoAdvance = false
        setContent { Themed(compact) { LogsScreen(LogSamples.waiting, {}, { true }) } }
        mainClock.advanceTimeBy(1_000)
        onNodeWithContentDescription("Opening the log of kubelet", substring = true).assertExists()
        onNodeWithText("No lines yet", substring = true).assertDoesNotExist()
        onNodeWithTag(LogsTags.EMPTY).assertDoesNotExist()
        mainClock.advanceTimeBy(QUIET_AFTER_MILLIS)
        onNodeWithContentDescription("Opening the log of kubelet", substring = true).assertDoesNotExist()
        onNodeWithText("No lines yet", substring = true).assertExists()
    }

    /** The copy notice says when the copy is cleared, in up to 40 words: it stays ten seconds, then goes. */
    @Test
    fun theCopyNoticeStaysTenSeconds() = runDesktopComposeUiTest(width = 400, height = 860) {
        val intents = mutableListOf<LogsIntent>()
        mainClock.autoAdvance = false
        setContent { Themed(compact) { LogsScreen(LogSamples.copiedNewest, { intents += it }, { true }) } }
        mainClock.advanceTimeBy(9_900)
        onNodeWithTag(LogsTags.COPIED).assertExists()
        assertTrue(LogsIntent.CopiedSaid !in intents, "still shown after 9.9 seconds")
        mainClock.advanceTimeBy(200)
        assertTrue(LogsIntent.CopiedSaid in intents, "gone after 10 seconds")
    }

    /**
     * A fault once seen: "Copied…" stayed on screen after the lock had cleared the
     * clipboard, and came back with the log after the unlock. The notice goes as soon as the copier says the copy left the
     * clipboard (cleared, replaced, or the app locked), also when that happened while the screen was not composed (the
     * lock removes it): the copier's state, not an event, says so.
     */
    @Test
    fun theCopyNoticeGoesWhenTheCopyLeavesTheClipboard() = runDesktopComposeUiTest(width = 400, height = 860) {
        val held = MutableStateFlow(true)
        val copier = object : TextCopier {
            override fun copy(text: String, sensitive: Boolean): Boolean = true

            override val sensitiveCopyHeld: StateFlow<Boolean> = held
        }
        val intents = mutableListOf<LogsIntent>()
        var shown by mutableStateOf(true)
        mainClock.autoAdvance = false
        setContent {
            Themed(compact) {
                CompositionLocalProvider(LocalTextCopier provides copier) {
                    if (shown) LogsScreen(LogSamples.copiedNewest, { intents += it }, { true })
                }
            }
        }
        mainClock.advanceTimeBy(1_000)
        onNodeWithTag(LogsTags.COPIED).assertExists()
        assertTrue(LogsIntent.CopiedSaid !in intents, "still on the clipboard")

        held.value = false
        mainClock.advanceTimeBy(100)
        assertEquals(listOf<LogsIntent>(LogsIntent.CopiedSaid), intents, "said at once, not after ten seconds")

        // The lock removed the log and cleared the copy; the unlock composes it again with the notice still in its state.
        intents.clear()
        shown = false
        mainClock.advanceTimeBy(100)
        shown = true
        mainClock.advanceTimeBy(100)
        assertEquals(listOf<LogsIntent>(LogsIntent.CopiedSaid), intents, "an old notice goes on the first frame after the unlock")
    }

    /** A copier that cannot tell (none, as on the desktop) leaves the notice to its ten seconds. */
    @Test
    fun aCopierThatCannotTellLeavesTheNoticeItsTenSeconds() = runDesktopComposeUiTest(width = 400, height = 860) {
        val copier = TextCopier { _, _ -> true }
        val intents = mutableListOf<LogsIntent>()
        mainClock.autoAdvance = false
        setContent {
            Themed(compact) {
                CompositionLocalProvider(LocalTextCopier provides copier) {
                    LogsScreen(LogSamples.copiedNewest, { intents += it }, { true })
                }
            }
        }
        mainClock.advanceTimeBy(9_900)
        assertTrue(LogsIntent.CopiedSaid !in intents)
        mainClock.advanceTimeBy(200)
        assertTrue(LogsIntent.CopiedSaid in intents)
    }

    /** "Time to take action" in Android's accessibility settings: who asked for longer has longer to read the notice. */
    @Test
    fun theCopyNoticeStaysAsLongAsTheAccessibilitySettingAsks() = runDesktopComposeUiTest(width = 400, height = 860) {
        val twoMinutes = object : AccessibilityManager {
            override fun calculateRecommendedTimeoutMillis(
                originalTimeoutMillis: Long,
                containsIcons: Boolean,
                containsText: Boolean,
                containsControls: Boolean,
            ): Long = maxOf(originalTimeoutMillis, 120_000)
        }
        val intents = mutableListOf<LogsIntent>()
        mainClock.autoAdvance = false
        setContent {
            Themed(compact) {
                CompositionLocalProvider(LocalAccessibilityManager provides twoMinutes) {
                    LogsScreen(LogSamples.copiedNewest, { intents += it }, { true })
                }
            }
        }
        mainClock.advanceTimeBy(119_000)
        assertTrue(LogsIntent.CopiedSaid !in intents, "still shown after 119 seconds")
        mainClock.advanceTimeBy(1_500)
        assertTrue(LogsIntent.CopiedSaid in intents, "gone after two minutes")
    }

    /**
     * The placeholder names the empty field only: with text in it, the field is still named, beside what is typed and not in
     * place of it, as a description of the field itself would be.
     */
    @Test
    fun theFilterKeepsItsNameWithTextInIt() = runDesktopComposeUiTest(width = 400, height = 860) {
        setContent { Themed(compact) { LogsScreen(LogSamples.kubelet, {}, { true }) } }
        onNodeWithTag(LogsTags.FILTER).assertTextContains("Filter lines")
        onNodeWithTag(LogsTags.FILTER).performTextInput("eth")
        val field = onNodeWithTag(LogsTags.FILTER).fetchSemanticsNode().config
        assertEquals("eth", field[SemanticsProperties.EditableText].text)
        onNode(hasContentDescription("Filter lines") and hasAnyAncestor(hasTestTag(LogsTags.FILTER)), useUnmergedTree = true).assertExists()
        onNode(hasTestTag(LogsTags.FILTER), useUnmergedTree = true)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
    }

    /** Each target is measured, and so is the way from one line to the next: neither may overlap the other. */
    @Test
    fun withLargeRowsEveryLineIsAtLeastFortyEightHigh() {
        for (state in listOf(LogSamples.kubelet, LogSamples.paused)) {
            for (scale in listOf(1f, 2f)) {
                for (wrap in listOf(true, false)) {
                    val shown = state.copy(following = false, wrap = wrap)
                    for ((size, width) in ScreenshotSize.entries.map { it to it.width } + narrowPhone) {
                        val cell = "$width dp wide, wrap $wrap at $scale"
                        val lines = lineBounds(shown, scale, large = true, size, width)
                        assertTrue(lines.isNotEmpty() && lines.all { it.height >= 48.dp }, "$cell: ${lines.map { it.height }}")
                        lines.zipWithNext { line, next -> assertTrue(next.top >= line.bottom, cell) }
                    }
                }
            }
        }
    }

    private val narrowPhone = ScreenshotSize.COMPACT to ScreenshotMatrix.LARGE_FONT_WIDTH

    /** Compact is the log as a page: a line as high as its text. */
    @Test
    fun withCompactRowsALineIsAsHighAsItsText() {
        val lines = lineBounds(LogSamples.kubelet.copy(following = false, wrap = false), scale = 1f, large = false)
        assertTrue(lines.size > 20 && lines.all { it.height in 18.dp..22.dp }, "${lines.map { it.height }}")
    }

    /** The space around the text of a high line opens it, too. */
    @Test
    fun aHighLineTakesTheTapAtItsEdges() = runDesktopComposeUiTest(width = 400, height = 860) {
        val intents = mutableListOf<LogsIntent>()
        val state = LogSamples.kubelet.copy(following = false, wrap = false)
        setContent { Themed(compact) { LargeRows { LogsScreen(state, intents::add, { true }) } } }
        val line = state.rows.first()
        for (edge in listOf<TouchInjectionScope.() -> Float>({ 1f }, { height - 1f })) {
            intents.clear()
            onNodeWithTag(logRowTag(line.key)).performTouchInput { click(Offset(40f, edge())) }
            assertTrue(LogsIntent.OpenLine(line as LogRow.Line) in intents, "$intents")
        }
    }

    private fun lineBounds(
        state: LogsState,
        scale: Float,
        large: Boolean,
        size: ScreenshotSize = ScreenshotSize.COMPACT,
        width: Int = size.width,
    ): List<DpRect> {
        var bounds = emptyList<DpRect>()
        val variant = ScreenshotVariant(size, ScreenshotTheme.DARK)
        ScreenshotMatrix.render(variant, width = width, fontScale = scale, content = {
            CompositionLocalProvider(LocalLargeRows provides large) { LogsScreen(state, {}, { true }) }
        }) {
            val isLine = SemanticsMatcher("a line") { node ->
                val tag = node.config.getOrNull(SemanticsProperties.TestTag)
                state.rows.any { it is LogRow.Line && logRowTag(it.key) == tag }
            }
            val lines = onAllNodes(isLine)
            bounds = lines.fetchSemanticsNodes().indices.map { lines[it].getUnclippedBoundsInRoot() }.sortedBy { it.top }
        }
        return bounds
    }

    /** A line opens on a tap, so a screen reader calls it a button, as every other row that opens something. */
    @Test
    fun aLineIsAButton() = runDesktopComposeUiTest(width = 400, height = 860) {
        setContent { Themed(compact) { LogsScreen(LogSamples.kubelet.copy(following = false), {}, { true }) } }
        onNodeWithTag(logRowTag(LogSamples.kubelet.rows.first().key))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
    }

    private fun ComposeUiTest.said(): List<String> = onAllNodesWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.ContentDescription].joinToString() }

    /** The log was opened to be read, and nothing would follow "Opening the log": the failure is said, without the node's words. */
    @Test
    fun aLogThatDoesNotOpenIsSaid() {
        for ((failure, sentence) in listOf(
            TalosFailure.PermissionDenied("not authorized") to "The log did not open: the certificate's roles do not allow it",
            TalosFailure.Unauthenticated to "The log did not open: the node rejected the client certificate",
            TalosFailure.Timeout to "The log did not open: no answer",
            TalosFailure.Protocol("not a line") to "The log did not open",
        )) {
            runDesktopComposeUiTest(width = 400, height = 860) {
                mainClock.autoAdvance = false
                var state by mutableStateOf(LogSamples.refused.copy(phase = LogPhase.Waiting))
                setContent { Themed(compact) { LogsScreen(state, {}, { true }) } }
                mainClock.advanceTimeBy(1_000)
                assertEquals(emptyList(), said())
                state = state.copy(phase = LogPhase.Failed(failure))
                mainClock.advanceTimeBy(1_000)
                assertEquals(listOf(sentence), said())
                onNodeWithTag(LogsTags.FAILURE).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
            }
        }
    }

    /** Back to the log asks the node again: the same failure is no news then, but it is after "Retry" or another one. */
    @Test
    fun aFailureToOpenIsSaidOnce() = runDesktopComposeUiTest(width = 400, height = 860) {
        mainClock.autoAdvance = false
        val opening = LogSamples.refused.copy(phase = LogPhase.Waiting)
        var state by mutableStateOf(opening)
        var shown by mutableStateOf(true)
        setContent {
            // As the shell keeps a screen's state while another one is over it.
            val holder = rememberSaveableStateHolder()
            Themed(compact) { if (shown) holder.SaveableStateProvider("log") { LogsScreen(state, {}, { true }) } }
        }
        fun turnsTo(next: LogsState): List<String> {
            state = next
            mainClock.advanceTimeBy(1_000)
            return said().also { mainClock.advanceTimeBy(5_000) }
        }
        val refused = "The log did not open: the certificate's roles do not allow it"
        assertEquals(listOf(refused), turnsTo(LogSamples.refused))
        assertEquals(emptyList(), said(), "it goes by itself")
        for (first in listOf(LogSamples.refused, opening)) {
            shown = false
            mainClock.advanceTimeBy(100)
            shown = true
            assertEquals(emptyList(), turnsTo(first))
            assertEquals(emptyList(), turnsTo(opening))
            assertEquals(emptyList(), turnsTo(LogSamples.refused), "back, from $first")
        }
        onNode(hasText("Retry") and hasClickAction()).performClick()
        assertEquals(emptyList(), turnsTo(opening))
        assertEquals(listOf(refused), turnsTo(LogSamples.refused), "asked for")
        turnsTo(opening)
        val silent = opening.copy(phase = LogPhase.Failed(TalosFailure.Timeout))
        assertEquals(listOf("The log did not open: no answer"), turnsTo(silent), "another failure")
        turnsTo(LogSamples.kubelet)
        turnsTo(opening)
        assertEquals(listOf("The log did not open: no answer"), turnsTo(silent), "it had opened meanwhile")
    }

    /** The filter's text survives a rotation, typed or not yet answered by the ViewModel. */
    @Test
    fun theFilterSurvivesARecreation() = runDesktopComposeUiTest(width = 400, height = 860) {
        var state by mutableStateOf(LogSamples.kubelet)
        val intents = mutableListOf<LogsIntent>()
        val recreation = RecreationTester(this)
        recreation.setContent { Themed(compact) { LogsScreen(state, { intents += it }, { true }) } }
        onNodeWithTag(LogsTags.FILTER).performTextInput("error")
        assertEquals(LogsIntent.FilterChanged("error"), intents.last())
        state = state.copy(filter = "error")
        recreation.recreate()
        onNodeWithTag(LogsTags.FILTER).assertTextContains("error")
        assertTrue(onAllNodes(hasTestTag(LogsTags.FILTER)).fetchSemanticsNodes().size == 1)
    }

    /** Typing goes on where it was, not before the text. The text is saved by the ViewModel alone, the field adds no copy. */
    @Test
    fun theCursorKeepsItsPlaceInTheFilterThroughATurn() = runDesktopComposeUiTest(width = 400, height = 860) {
        var state by mutableStateOf(LogSamples.kubelet)
        val recreation = RecreationTester(this)
        val onIntent = { intent: LogsIntent -> if (intent is LogsIntent.FilterChanged) state = state.copy(filter = intent.text) }
        recreation.setContent { Themed(compact) { LogsScreen(state, onIntent, { true }) } }
        fun typed() = onNodeWithTag(LogsTags.FILTER).fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        onNodeWithTag(LogsTags.FILTER).performTextInput("eth")
        assertTrue("eth" !in recreation.savedText(), recreation.savedText())
        recreation.recreate()
        onNodeWithTag(LogsTags.FILTER).performTextInput("0")
        assertEquals("eth0", typed())
        onNodeWithTag(LogsTags.FILTER).performTextInputSelection(TextRange(1))
        recreation.recreate()
        onNodeWithTag(LogsTags.FILTER).performTextInput("x")
        assertEquals("exth0", typed())
    }

    /** After a lock the rows come later than the screen: the field starts with the ViewModel's filter, not with theirs. */
    @Test
    fun theFieldShowsTheFilterBeforeItsRowsAreThere() = runDesktopComposeUiTest(width = 400, height = 860) {
        setContent {
            Themed(compact) { LogsScreen(LogsState(LogSamples.kubelet.route), {}, { true }, typedFilter = "eth") }
        }
        onNodeWithTag(LogsTags.FILTER).assertTextContains("eth")
    }

    /**
     * The filter is technical text and may name a host or a secret, so the keyboard is asked not to
     * learn it (`PrivateKeyboard`, as the typed hostname of a write), in the narrow and the wide layout alike.
     */
    @Test
    fun theFilterIsAPrivateField() {
        listOf(compact, ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK)).forEach { variant ->
            runDesktopComposeUiTest(width = variant.size.width, height = variant.size.height) {
                val privacy = MarkingKeyboardPrivacy()
                setContent { Themed(variant) { privacy.Provide { LogsScreen(LogSamples.kubelet, {}, { true }) } } }
                onNode(hasTestTag(LogsTags.FILTER) and hasAnyAncestor(hasTestTag(MarkingKeyboardPrivacy.PRIVATE_KEYBOARD_TAG)))
                    .assertExists()
                assertTrue(privacy.wrapped >= 1)
            }
        }
    }
}
