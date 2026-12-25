package io.github.johnnycube.poctos.ui.keys

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import io.github.johnnycube.poctos.ui.tooltip.TooltipHost
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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
        KeepsKeyboardClosed(keys.memory) {
            CompositionLocalProvider(LocalScreenKeys provides keys) { TooltipHost { content() } }
        }
    }
    val inFront = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(inFront) { if (!inFront) keys.forgetHeld() }
    val rule = rememberFocusRule()
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(ime, density) { snapshotFlow { ime.getBottom(density) > 0 }.collect(keys.memory::keyboard) }
    val keyboard by rememberUpdatedState(LocalSoftwareKeyboardController.current)
    LaunchedEffect(ime, density, inFront) {
        if (inFront) keys.memory.bringKeyboardBack(snapshotFlow { ime.getBottom(density) > 0 }) { keyboard?.show() }
    }
    DisposableEffect(keys) { onDispose { keys.memory.windowGoes() } }
    LaunchedEffect(screens.lastOrNull()) { keys.memory.settle(screens, rule, keys::covered) }
    LaunchedEffect(keys.hasFocus) {
        if (keys.hasFocus) return@LaunchedEffect
        // Whoever knows better where the focus belongs asks first.
        repeat(FRAMES_FOR_OTHERS) { withFrameNanos {} }
        rule.waitUntilKnown()
        if (keys.hasFocus) return@LaunchedEffect
        if (!keys.covered && keys.memory.lastPlace(rule)?.let { keys.memory.give(it, rule) } == true) return@LaunchedEffect
        (keys.panes.maxByOrNull { it.rank }?.start ?: keys.start).request()
    }
}

/**
 * Closes the on-screen keyboard where a field that nobody was typing into got its focus back. Asked for with the focus it
 * would come too early: Compose starts the input of the field later, and opens the keyboard with it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun KeepsKeyboardClosed(memory: FocusMemory, content: @Composable () -> Unit) {
    val keyboard by rememberUpdatedState(LocalSoftwareKeyboardController.current)
    val interceptor = remember(memory) {
        PlatformTextInputInterceptor { request, next ->
            coroutineScope {
                launch(start = CoroutineStart.UNDISPATCHED) { next.startInputMethod(request) }
                // In the same step, so the keyboard does not show for a moment.
                if (memory.staysClosed) keyboard?.hide()
                awaitCancellation()
            }
        }
    }
    InterceptPlatformTextInput(interceptor, content)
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

/**
 * For what stands above the panes and says of them all what they show, as the band of the demo: a screen reader comes to it
 * before the first pane, as the eye does. A group, as Compose sorts only those and what is a stop itself.
 */
fun Modifier.readBeforePanes(): Modifier = semantics {
    isTraversalGroup = true
    traversalIndex = PANE_FIRST - 1
}

/** Of the first pane; the chrome around the panes has the default index, 0, and there are never as many panes. */
internal const val PANE_FIRST = -10f

private const val FRAMES_FOR_OTHERS = 3
