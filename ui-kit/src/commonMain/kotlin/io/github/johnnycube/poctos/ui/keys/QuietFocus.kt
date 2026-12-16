package io.github.johnnycube.poctos.ui.keys

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager

/**
 * Lets the focus go to a control when the app asks for it, also in touch mode, where Compose gives a button none: a
 * screen reader follows the focus there. A touch on it asks for nothing, and a focus that came by a key ends with the next
 * touch as ever. [only]: nothing but the app gives it the focus, so Tab passes it.
 *
 * Once given it is allowed for as long as it lasts, and by one modifier for good: Compose asks `canFocus` again whenever
 * the modifier is renewed and takes the focus away on a no, which [KeyHost] would give back for ever.
 */
internal class AskedFocus(private val only: Boolean = false) {
    private val requester = FocusRequester()
    private var asked = false
    private var keeps = only

    /** The focus is here itself, not on a control inside. */
    var active = false
        private set

    /** [inTouch]: asked for in touch mode, for a screen reader. */
    fun request(inTouch: Boolean = false): Boolean {
        asked = true
        try {
            if (inTouch) keeps = true
            return requester.requestFocusIfThere()
        } finally {
            asked = false
        }
    }

    fun modifier(onFocused: () -> Unit = {}): Modifier = Modifier
        .focusRequester(requester)
        .onFocusChanged {
            if (it.isFocused && !active) onFocused()
            if (!it.isFocused && active) keeps = only
            active = it.isFocused
        }
        .focusProperties { if (asked || (active && keeps)) canFocus = true else if (only) canFocus = false }
}

/**
 * A place that can hold the focus without being a stop: the start of a pane or a sheet, so that keys still arrive and
 * the next Tab goes to the first control after it. Tab never stops here, and a screen reader knows nothing of it.
 */
@Stable
class QuietFocus {
    private val focus = AskedFocus(only = true)

    /** The focus is here itself, not on a control inside. */
    internal val active: Boolean get() = focus.active

    fun request(): Boolean = focus.request()

    internal val modifier: Modifier = focus.modifier().focusTarget()
}

fun Modifier.quietFocus(focus: QuietFocus): Modifier = then(focus.modifier)

/**
 * Asks for the focus only of a control that is there after the frame: it may be gone or disabled meanwhile, and a
 * request without a control throws on some Compose versions. Then the focus stays put, and the answer is false.
 */
fun FocusRequester.requestFocusIfThere(): Boolean = try {
    requestFocus()
} catch (_: IllegalStateException) {
    false
}

/**
 * On the control that opens a sheet: when [open] ends, the focus is back on it, for a keyboard and a screen reader
 * ([FocusRule]).
 */
@Composable
fun Modifier.focusAfter(open: Boolean): Modifier {
    val rule = rememberFocusRule()
    val focus = remember { AskedFocus() }
    var opened by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        val closed = opened && !open
        opened = open
        if (!closed || !rule.moves) return@LaunchedEffect
        rule.waitUntilKnown()
        focus.request(rule.inTouch)
    }
    return then(remember(focus) { focus.modifier() })
}

/**
 * On a button that is disabled while its request runs ([working]), which takes the keyboard focus from it: after a request
 * that leaves the button there, as a failed one, the focus is back on it. Only where it was on it before.
 */
@Composable
fun Modifier.focusBackAfter(working: Boolean): Modifier {
    val modes = LocalInputModeManager.current
    val kept = remember { KeptFocus() }
    // Read while composing the change, before the disabled button loses the focus.
    if (working && !kept.working) kept.due = kept.focused
    kept.working = working
    LaunchedEffect(working) {
        if (working || !kept.due) return@LaunchedEffect
        kept.due = false
        if (modes.inputMode == InputMode.Keyboard) kept.requester.requestFocusIfThere()
    }
    return focusRequester(kept.requester).onFocusChanged { kept.focused = it.isFocused }
}

private class KeptFocus {
    val requester = FocusRequester()
    var focused = false
    var working = false
    var due = false
}

/**
 * The row a screen was left by, saved with the screen: coming back, the keyboard focus is on that row again instead of
 * at the start of the list. Nothing is taken from a control that has the focus, such as a tile of the rail, and nothing
 * from the pane that the row opened beside its list: after a rotation both are there again, and the row is kept for when
 * the list comes back alone.
 */
@Stable
class ReturnFocus internal constructor(private val left: MutableState<String?>) {
    internal var due by mutableStateOf(left.value)

    init {
        left.value = null
    }

    /** The user leaves this screen, or opens a pane beside it, through the row [key]. */
    fun leavingBy(key: String) {
        left.value = key
    }
}

@Composable
fun rememberReturnFocus(): ReturnFocus {
    val left = rememberSaveable { mutableStateOf<String?>(null) }
    val focus = remember(left) { ReturnFocus(left) }
    // Only the first frames count: a row that is scrolled into view later must not pull the focus.
    LaunchedEffect(focus) {
        repeat(RETURN_FRAMES) { withFrameNanos {} }
        focus.due = null
    }
    return focus
}

/** On the row [key] of a screen that remembers [focus]. */
@Composable
fun Modifier.returnsFocus(focus: ReturnFocus, key: String): Modifier {
    val requester = remember { FocusRequester() }
    val modes = LocalInputModeManager.current
    val keys = LocalScreenKeys.current
    val rank = LocalPaneRank.current
    val due = focus.due == key
    LaunchedEffect(due) {
        if (!due) return@LaunchedEffect
        focus.due = null
        if (keys != null && keys.panes.any { it.rank > rank }) {
            focus.leavingBy(key)
            return@LaunchedEffect
        }
        if (modes.inputMode == InputMode.Keyboard && keys?.holdsFocus != true) requester.requestFocusIfThere()
    }
    return focusRequester(requester)
}

private const val RETURN_FRAMES = 3
