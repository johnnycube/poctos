package io.github.johnnycube.poctos.ui.activity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * A failure that stays on screen while its Retry runs. Without it a Retry blinks: the failure, a blank page or a
 * skeleton, then the same failure again a moment later. With it the failure keeps its place and its Retry button shows
 * progress ([ButtonProgress]) until the answer replaces the whole block.
 *
 * Call [hold] from the Retry button with what is shown, then start the retry; show [heldWhile] instead of the loading
 * state while it is not null.
 */
@Stable
class RetryHold<T : Any> internal constructor() {
    internal var held: T? by mutableStateOf(null)

    fun hold(shown: T) {
        held = shown
    }

    /** The held failure while [loading], else null. */
    fun heldWhile(loading: Boolean): T? = held?.takeIf { loading }
}

/** A [RetryHold] that lets go as soon as [loading] ends, whatever the retry brought. */
@Composable
fun <T : Any> rememberRetryHold(loading: Boolean): RetryHold<T> {
    val hold = remember { RetryHold<T>() }
    LaunchedEffect(loading) { if (!loading) hold.held = null }
    return hold
}
