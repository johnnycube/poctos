package io.github.johnnycube.poctos.app.clipboard

import android.app.Application
import android.content.ClipboardManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.contextmenu.data.ProcessTextKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.LogPhase
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.feature.logs.LINE_SHEET_TAG
import io.github.johnnycube.poctos.feature.logs.LogRow
import io.github.johnnycube.poctos.feature.logs.LogsScreen
import io.github.johnnycube.poctos.feature.logs.LogsState
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A partial copy out of the log line sheet (Q63): the user long-presses part of a line and taps Copy in the selection's
 * own toolbar, not **Copy line**. It must reach [SensitiveClipboard] like the button does, flagged and marked, so it is
 * cleared after 60 seconds and on lock, and without the marks `UntrustedText` draws. The real log screen, the real
 * `ProvideClipboard` and Compose's real selection, on a fake clipboard port. As pock8s's `LineSheetCopyTest`.
 *
 * The toolbar is a fake that taps Copy for the test ([TestToolbar]): Android's is a floating window Robolectric does not
 * draw. The item it taps is the one Compose built for the selection, so the copy runs as it does on a phone. Native
 * graphics, because the legacy text layout of Robolectric finds no word under the finger in text with the isolation
 * marks of `UntrustedText`. On API 30, like the other activity tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R], shadows = [NoMagnifier::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LineSheetCopyTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob())
    private val port = FakePort()
    private val toolbar = TestToolbar()

    @After
    fun tearDown() = scope.cancel()

    private class FakePort : ClipboardPort {
        data class Clip(val text: String, val sensitive: Boolean, val marker: String)

        var clip: Clip? = null

        override fun put(text: CharSequence, sensitive: Boolean, marker: String): Boolean {
            clip = Clip(text.toString(), sensitive, marker)
            return true
        }

        override fun marker(): ClipMarker = ClipMarker.Readable(clip?.marker, sensitive = clip?.sensitive == true)

        override fun clear() {
            clip = null
        }

        override fun clearUnseen() = clear()
    }

    @Composable
    private fun Sheet() {
        CompositionLocalProvider(LocalTextContextMenuToolbarProvider provides toolbar) {
            PoctosTheme { LogsScreen(state, onIntent = {}, onCopy = { true }) }
        }
    }

    /** Long press selects the word under the finger, the token, and opens the toolbar. */
    private fun longPressTheLine() {
        compose.onNode(hasText(TOKEN, substring = true) and hasAnyAncestor(hasTestTag(LINE_SHEET_TAG)))
            .performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun selectAndCopy() {
        longPressTheLine()
        toolbar.tapCopy()
        compose.waitForIdle()
    }

    @Test
    fun aSelectionCopiedInTheLineSheetIsASensitiveCopy() {
        val clipboard = SensitiveClipboard(port, scope, newMarker = { "marker" })
        compose.setContent { ProvideClipboard(clipboard) { Sheet() } }

        selectAndCopy()

        val clip = assertNotNull(port.clip, "the selection reached SensitiveClipboard")
        assertEquals(TOKEN, clip.text, "the selection without the isolation marks the screen draws around it")
        assertEquals(true, clip.sensitive)
        assertEquals("marker", clip.marker)
        clipboard.onLock()
        assertNull(port.clip, "the lock takes it off the clipboard")
    }

    /** The control: without the provider the same copy goes to the platform as a plain clip, so the test above sees the provider. */
    @Test
    fun withoutTheProviderTheSameCopyIsPlain() {
        compose.setContent { Sheet() }

        selectAndCopy()

        val system = ApplicationProvider.getApplicationContext<Application>().getSystemService(ClipboardManager::class.java)
        assertTrue(TOKEN in system.primaryClip?.getItemAt(0)?.text.toString())
        assertFalse(system.primaryClipDescription?.extras?.containsKey(AndroidClipboardPort.EXTRA_MARKER) == true)
        assertNull(port.clip)
    }

    /** Owner decision Q59: Copy and Select all, and no other app the text could be handed to. */
    @Test
    fun theMenuOfTheSelectionOffersCopyAndSelectAllOnly() {
        installTextProcessor(compose.activity)
        compose.setContent { ProvideClipboard(SensitiveClipboard(port, scope)) { Sheet() } }

        longPressTheLine()

        // Compose leaves Select all out when the selection already is all the text, as the one word of this sheet is.
        val keys = toolbar.components().map { it.key }.toSet()
        assertTrue(TextContextMenuKeys.CopyKey in keys, keys.toString())
        assertTrue(keys.all { it == TextContextMenuKeys.CopyKey || it == TextContextMenuKeys.SelectAllKey }, keys.toString())
    }

    /** The control: with Compose's smart selection on, the same menu lists the text processor, so the test above sees it. */
    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun withSmartSelectionTheSameMenuOffersTheOtherApp() {
        installTextProcessor(compose.activity)
        assertFalse(ComposeFoundationFlags.isSmartSelectionEnabled, "the application turned it off before the first composition")
        ComposeFoundationFlags.isSmartSelectionEnabled = true
        try {
            compose.setContent { ProvideClipboard(SensitiveClipboard(port, scope)) { Sheet() } }

            longPressTheLine()
            // Smart selection asks the classifier off the main thread before it shows the menu.
            compose.waitUntil(timeoutMillis = 10_000) { toolbar.isOpen }

            assertTrue(toolbar.components().any { it.key is ProcessTextKey }, toolbar.components().toString())
        } finally {
            keepSelectionsInTheApp()
        }
    }

    private companion object {
        /** One word, so the long press selects all of it. */
        const val TOKEN = "eyJhbGciOiJIUzI1NiJ9"

        private val machine = Route.Machine(ClusterId("homelab"), "10.20.0.22", "talos-worker-2", controlPlane = false)
        private val line = LogRow.Line(key = 1, line = LogLine(TOKEN))
        val state = LogsState(
            route = Route.Logs.of(machine, LogSource.Service("kubelet")),
            phase = LogPhase.Following,
            rows = listOf(line),
            selected = line,
        )
    }
}
