package io.github.johnnycube.poctos.ui.keys

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import io.github.johnnycube.poctos.ui.tooltip.TooltipHost

/**
 * The root of everything a keyboard reaches: hands the keys to [keys], draws the tooltips, and never lets the focus fall
 * to nothing. Compose hands a key only to what has the focus, so when the control that had it goes away (its screen was
 * left, its list reloaded into a failure) and nothing else took it, the focus goes to the same control if another layout
 * shows it elsewhere ([FocusMemory]), else to the start of the pane opened last ([KeyPane]), or of the window.
 *
 * [screens] are the open screens, the top one last, by the names their panes have: [FocusMemory] moves the focus with
 * them.
 */
@Composable
fun KeyHost(
    keys: ScreenKeys,
    modifier: Modifier = Modifier,
    screens: List<String> = emptyList(),
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .onFocusChanged { keys.hasFocus = it.hasFocus }
            .onPreInterceptKeyBeforeSoftKeyboard(keys::watchBeforeKeyboardApp)
            .onPreviewKeyEvent(keys::watch)
            .onKeyEvent(keys::onKey)
            .quietFocus(keys.start),
    ) {
        CompositionLocalProvider(LocalScreenKeys provides keys) { TooltipHost { content() } }
    }
    val inFront = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(inFront) { if (!inFront) keys.forgetHeld() }
    val rule = rememberFocusRule()
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(ime, density) { snapshotFlow { ime.getBottom(density) > 0 }.collect(keys.memory::keyboard) }
    DisposableEffect(keys) { onDispose { keys.memory.windowGoes() } }
    LaunchedEffect(screens.lastOrNull()) { keys.memory.settle(screens, rule, keys::covered) }
    LaunchedEffect(keys.hasFocus) {
        if (keys.hasFocus) return@LaunchedEffect
        // Whoever knows better where the focus belongs asks first.
        repeat(FRAMES_FOR_OTHERS) { withFrameNanos {} }
        rule.waitUntilKnown()
        if (keys.hasFocus) return@LaunchedEffect
        if (!keys.covered && keys.memory.lastPlace(rule)?.focus?.request(rule.inTouch) == true) return@LaunchedEffect
        (keys.panes.maxByOrNull { it.rank }?.start ?: keys.start).request()
    }
}

internal class Pane(val rank: Int, val start: QuietFocus)

/**
 * One pane of the window; the one opened later has the higher [rank]. See [KeyHost]. [screen] names what it shows. A screen
 * reader goes through it as a whole, before the next pane and before the dock, the rail or the breadcrumb, as Tab does.
 */
@Composable
fun KeyPane(rank: Int, modifier: Modifier = Modifier, screen: String? = null, content: @Composable BoxScope.() -> Unit) {
    val keys = LocalScreenKeys.current
    val pane = remember(rank) { Pane(rank, QuietFocus()) }
    DisposableEffect(keys, pane) {
        keys?.panes?.add(pane)
        onDispose { keys?.panes?.remove(pane) }
    }
    Box(
        modifier
            .semantics {
                isTraversalGroup = true
                traversalIndex = PANE_FIRST + rank
            }
            .quietFocus(pane.start),
    ) {
        CompositionLocalProvider(LocalPaneRank provides rank, LocalPaneScreen provides screen) { content() }
    }
}

/** Of the first pane; the chrome around the panes has the default index, 0, and there are never as many panes. */
internal const val PANE_FIRST = -10f

private const val FRAMES_FOR_OTHERS = 3
