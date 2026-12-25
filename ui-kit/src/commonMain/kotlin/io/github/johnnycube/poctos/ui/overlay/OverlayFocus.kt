package io.github.johnnycube.poctos.ui.overlay

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import io.github.johnnycube.poctos.ui.keys.AskedFocus
import io.github.johnnycube.poctos.ui.keys.LocalPaneRank
import io.github.johnnycube.poctos.ui.keys.LocalScreenKeys
import io.github.johnnycube.poctos.ui.keys.QuietFocus
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.keys.rememberFocusRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The keyboard side of an [Overlay]; what it does is said there. */
internal class OverlayFocus(private val manager: FocusManager, private val scope: CoroutineScope, held: Set<Key>) {
    val start = QuietFocus()
    val end = QuietFocus()

    /** For a screen reader, which knows nothing of [start]. */
    val title = AskedFocus(only = true)
    var inside by mutableStateOf(false)
    val heldFromBefore = held.toMutableSet()

    /** Takes a key that was pressed for what was there before, until it is let go. */
    fun takesOldKey(event: KeyEvent): Boolean {
        if (event.key !in heldFromBefore) return false
        if (event.type == KeyEventType.KeyUp) heldFromBefore -= event.key
        return true
    }

    private var goingRound = false

    /**
     * From the last control to the first and back, after the move that would have left. Once for a key: the search asks
     * to leave for every control outside, and a sheet without a control that takes the focus must not go round for ever.
     */
    fun goRound(direction: FocusDirection) {
        if (goingRound) return
        goingRound = true
        scope.launch {
            try {
                (if (direction == FocusDirection.Next) start else end).request()
                manager.moveFocus(direction)
            } finally {
                goingRound = false
            }
        }
    }
}

@Composable
internal fun rememberOverlayFocus(onDismiss: () -> Unit): OverlayFocus {
    val keys = LocalScreenKeys.current
    val manager = LocalFocusManager.current
    val modes = LocalInputModeManager.current
    val scope = rememberCoroutineScope()
    val focus = remember { OverlayFocus(manager, scope, keys?.heldNow().orEmpty()) }
    if (keys != null) {
        val pane = LocalPaneRank.current
        // The rank can change while this is open: a screen beside it closes, or the window gets another layout.
        val entry =
            remember(pane) { ScreenKeys.OpenOverlay(focus.heldFromBefore, onDismiss, pane) { if (!focus.inside) focus.start.request() } }
        SideEffect { entry.close = onDismiss }
        DisposableEffect(keys, entry) {
            keys.overlays += entry
            onDispose { keys.overlays -= entry }
        }
    }
    // A touch leaves the focus in a text field behind the sheet; the first key of a keyboard then brings it in here.
    val keyboard = modes.inputMode == InputMode.Keyboard
    LaunchedEffect(keyboard) {
        if (!keyboard) return@LaunchedEffect
        // The panel is laid out a frame after this is composed: its start takes the focus only then.
        repeat(FRAMES_TO_LAY_OUT) {
            if (focus.inside) return@LaunchedEffect
            focus.start.request()
            withFrameNanos {}
        }
    }
    // Left alone a screen reader takes the first thing on the screen, which on a tablet is in the pane beside the sheet.
    val rule = rememberFocusRule()
    LaunchedEffect(rule) {
        if (!rule.reader) return@LaunchedEffect
        rule.waitUntilKnown()
        repeat(FRAMES_TO_LAY_OUT) {
            if (focus.title.request()) {
                keys?.memory?.readerComes()
                return@LaunchedEffect
            }
            withFrameNanos {}
        }
    }
    return focus
}

/** Fewer than `KeyHost` waits before it puts the focus behind the sheet. */
private const val FRAMES_TO_LAY_OUT = 3

internal fun Modifier.overlayFocus(focus: OverlayFocus): Modifier = onFocusChanged { focus.inside = it.hasFocus }
    .onPreviewKeyEvent(focus::takesOldKey)
    .focusProperties {
        onExit = {
            when (requestedFocusDirection) {
                FocusDirection.Next, FocusDirection.Previous -> {
                    val direction = requestedFocusDirection
                    cancelFocusChange()
                    focus.goRound(direction)
                }
                FocusDirection.Up, FocusDirection.Down, FocusDirection.Left, FocusDirection.Right -> cancelFocusChange()
                // A touch, or a control that asks for the focus itself, may take it out.
                else -> Unit
            }
        }
    }
    .focusGroup()
