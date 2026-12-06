package io.github.johnnycube.poctos.ui.activity

import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What a pane showed last, kept across a change of the pane's route.
 *
 * A namespace or kind switch replaces the list's route in place, and with it the list's ViewModel and composition: the
 * new list starts empty. Through the handoff it can read what the old one showed and keep it on screen as
 * [StaleContent] until its own first data arrives, instead of flashing a blank page (spec, "Loading and waiting").
 * Each feature decides what it stores and when it may reuse it, for example only rows of the same cluster and kind.
 *
 * The shell provides one handoff per pane slot through [LocalPaneHandoff]; it lives in memory only and goes with the
 * shell's composition, so locking the app drops it. Writes happen in effects, reads once when a pane's content enters,
 * so the value is plain, not snapshot state.
 */
@Stable
class PaneHandoff {
    private var last: Any? = null

    fun put(content: Any) {
        last = content
    }

    fun peek(): Any? = last
}

/** The handoff of the pane the composable is drawn in, or null outside the shell (tests, previews). */
val LocalPaneHandoff = staticCompositionLocalOf<PaneHandoff?> { null }
