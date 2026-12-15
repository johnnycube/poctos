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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.feature.clusters.AddClusterScreen
import io.github.johnnycube.poctos.feature.clusters.AddClusterState
import io.github.johnnycube.poctos.ui.text.UntrustedText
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
 * A copy of selected text: the user long-presses a word and taps Copy in the selection's own toolbar. It must reach
 * [SensitiveClipboard] like a Copy button does, flagged and marked, so it is cleared after 60 seconds and on lock, and
 * without the invisible marks `UntrustedText` draws around a value. The real import screen, where poctos's selectable
 * text is, the real `ProvideClipboard` and Compose's real selection, on a fake clipboard port; the log line sheet has
 * its own, `LineSheetCopyTest`. And what the selection's menu offers: Copy and Select all, no other app.
 *
 * The toolbar is a fake that taps Copy for the test ([TestToolbar]): Android's is a floating window Robolectric does not
 * draw. The item it taps is the one Compose built for the selection, so the copy runs as it does on a phone. Native
 * graphics, because the legacy text layout of Robolectric finds no word under the finger in text with the isolation
 * marks of `UntrustedText`. On API 30, like the other activity tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R], shadows = [NoMagnifier::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectionCopyTest {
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
    private fun WithToolbar(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalTextContextMenuToolbarProvider provides toolbar) { PoctosTheme(content = content) }
    }

    /** The first step of the import, with the `talosctl` command to select. */
    @Composable
    private fun ImportScreen() {
        WithToolbar { AddClusterScreen(AddClusterState(), onIntent = {}, onOpenFile = {}, onPaste = {}) }
    }

    /** A value from a machine, drawn as every such value is, in a selection. */
    @Composable
    private fun SelectableValue() {
        WithToolbar { SelectionContainer { UntrustedText(TOKEN) } }
    }

    /** Long press selects the word under the finger and opens the toolbar. */
    private fun longPressTheCommand() {
        compose.onNode(hasText(COMMAND)).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun longPressTheValue() {
        compose.onNode(hasText(TOKEN)).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun copy() {
        toolbar.tapCopy()
        compose.waitForIdle()
    }

    @Test
    fun aSelectionCopiedOnTheImportScreenIsASensitiveCopy() {
        val clipboard = SensitiveClipboard(port, scope, newMarker = { "marker" })
        compose.setContent { ProvideClipboard(clipboard) { ImportScreen() } }

        longPressTheCommand()
        copy()

        val clip = assertNotNull(port.clip, "the selection reached SensitiveClipboard")
        assertTrue(clip.text.isNotBlank() && clip.text in COMMAND, clip.text)
        assertEquals(true, clip.sensitive)
        assertEquals("marker", clip.marker)
        clipboard.onLock()
        assertNull(port.clip, "the lock takes it off the clipboard")
    }

    @Test
    fun aSelectedValueIsCopiedWithoutTheMarksOfTheRenderer() {
        compose.setContent { ProvideClipboard(SensitiveClipboard(port, scope)) { SelectableValue() } }

        longPressTheValue()
        copy()

        val clip = assertNotNull(port.clip, "the selection reached SensitiveClipboard")
        assertEquals(TOKEN, clip.text, "the selection without the isolation marks the screen draws around it")
        assertEquals(true, clip.sensitive)
    }

    /**
     * The control: without the provider the same copy goes to the platform as a plain clip, marks and all, so the test
     * above sees the provider take them out.
     */
    @Test
    fun withoutTheProviderTheSameCopyIsPlainAndKeepsTheMarks() {
        compose.setContent { SelectableValue() }

        longPressTheValue()
        copy()

        val system = ApplicationProvider.getApplicationContext<Application>().getSystemService(ClipboardManager::class.java)
        val text = system.primaryClip?.getItemAt(0)?.text.toString()
        assertTrue(TOKEN in text && text != TOKEN && FIRST_STRONG_ISOLATE in text, text)
        assertFalse(system.primaryClipDescription?.extras?.containsKey(AndroidClipboardPort.EXTRA_MARKER) == true)
        assertNull(port.clip)
    }

    /** Owner decision Q59: Copy and Select all, and no other app the text could be handed to. */
    @Test
    fun theMenuOfASelectionOffersCopyAndSelectAllOnly() {
        installTextProcessor(compose.activity)
        compose.setContent { ProvideClipboard(SensitiveClipboard(port, scope)) { ImportScreen() } }

        longPressTheCommand()

        // Compose leaves Select all out when the selection already is all the text, as a one-word text is.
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
            compose.setContent { ProvideClipboard(SensitiveClipboard(port, scope)) { ImportScreen() } }

            longPressTheCommand()
            // Smart selection asks the classifier off the main thread before it shows the menu.
            compose.waitUntil(timeoutMillis = 10_000) { toolbar.isOpen }

            assertTrue(toolbar.components().any { it.key is ProcessTextKey }, toolbar.components().toString())
        } finally {
            keepSelectionsInTheApp()
        }
    }

    private companion object {
        /** As `add_reader_command` in feature-clusters' strings. */
        const val COMMAND = "talosctl config new poctos-talosconfig --roles os:reader"

        /** One word, so the long press selects all of it. */
        const val TOKEN = "eyJhbGciOiJIUzI1NiJ9"

        /** The mark `UntrustedText` opens a value with. */
        const val FIRST_STRONG_ISOLATE = "⁨"
    }
}
