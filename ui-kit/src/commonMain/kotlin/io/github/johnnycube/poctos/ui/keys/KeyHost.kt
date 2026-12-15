package io.github.johnnycube.poctos.ui.keys

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import io.github.johnnycube.poctos.ui.tooltip.TooltipHost

/**
 * The root of everything a keyboard reaches: hands the keys to [keys], draws the tooltips, and never lets the focus fall
 * to nothing. Compose hands a key only to what has the focus, so when the control that had it goes away (its screen was
 * left, its list reloaded into a failure) and nothing else took it, the focus goes to the start of the pane opened
 * last ([KeyPane]), or to the start of the window. It also sees a second finger anywhere, which ends a hold to confirm.
 */
@Composable
fun KeyHost(keys: ScreenKeys, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .onFocusChanged { keys.hasFocus = it.hasFocus }
            .onPreInterceptKeyBeforeSoftKeyboard(keys::watchBeforeKeyboardApp)
            .onPreviewKeyEvent(keys::watch)
            .onKeyEvent(keys::onKey)
            .pointerInput(keys) {
                awaitPointerEventScope {
                    while (true) {
                        val touches = awaitPointerEvent(PointerEventPass.Initial).changes
                        keys.fingers = touches.count { it.pressed }
                        if (touches.count { it.pressed || it.previousPressed } > 1) keys.disturb()
                    }
                }
            }
            .quietFocus(keys.start),
    ) {
        CompositionLocalProvider(LocalScreenKeys provides keys) { TooltipHost { content() } }
    }
    val inFront = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(inFront) { if (!inFront) keys.forgetHeld() }
    LaunchedEffect(keys.hasFocus) {
        if (keys.hasFocus) return@LaunchedEffect
        // Whoever knows better where the focus belongs asks first.
        repeat(FRAMES_FOR_OTHERS) { withFrameNanos {} }
        if (!keys.hasFocus) (keys.panes.maxByOrNull { it.rank }?.start ?: keys.start).request()
    }
}

internal class Pane(val rank: Int, val start: QuietFocus)

/** One pane of the window; the one opened later has the higher [rank]. See [KeyHost]. */
@Composable
fun KeyPane(rank: Int, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val keys = LocalScreenKeys.current
    val pane = remember(rank) { Pane(rank, QuietFocus()) }
    DisposableEffect(keys, pane) {
        keys?.panes?.add(pane)
        onDispose { keys?.panes?.remove(pane) }
    }
    Box(modifier.quietFocus(pane.start)) { CompositionLocalProvider(LocalPaneRank provides rank) { content() } }
}

private const val FRAMES_FOR_OTHERS = 3
