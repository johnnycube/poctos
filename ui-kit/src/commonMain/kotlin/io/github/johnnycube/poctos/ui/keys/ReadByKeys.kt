package io.github.johnnycube.poctos.ui.keys

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.launch

/**
 * A list that is only read, with nothing in it to press (a licence, a machine's mounts): without a stop of its own a
 * keyboard could not scroll it. The whole list is one stop with the focus ring; the arrow keys scroll by a few lines, Page
 * up, Page down, Home and End as everywhere. An arrow at the end of the list goes on to the next control. A screen
 * reader goes through the list's items and knows nothing of the stop.
 */
@Composable
fun Modifier.readByKeys(state: LazyListState): Modifier {
    val scope = rememberCoroutineScope()
    val keys = remember(state) { ReadingKeys(state) }
    return focusRing(PoctosTheme.colors.accent, RectangleShape, outset = 0.dp)
        .onKeyEvent { event ->
            val scroll = keys.scrollFor(event.key) ?: return@onKeyEvent false
            if (event.type == KeyEventType.KeyDown) scope.launch { scroll() }
            true
        }
        .focusTarget()
}

private class ReadingKeys(private val state: LazyListState) {
    private val page: Float get() = state.layoutInfo.viewportSize.height * PAGE

    /** Null for a key that scrolls nothing here: another one, or an arrow at that end of the list. */
    fun scrollFor(key: Key): (suspend () -> Unit)? = when (key) {
        Key.DirectionDown -> if (state.canScrollForward) ({ state.animateScrollBy(page * STEP) }) else null
        Key.DirectionUp -> if (state.canScrollBackward) ({ state.animateScrollBy(-page * STEP) }) else null
        Key.PageDown -> ({ state.animateScrollBy(page) })
        Key.PageUp -> ({ state.animateScrollBy(-page) })
        Key.MoveHome -> ({ state.scrollToItem(0) })
        Key.MoveEnd -> ({ state.scrollToItem((state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) })
        else -> null
    }

    private companion object {
        /** A page keeps a little of the one before, so no line is skipped. */
        const val PAGE = 0.9f
        const val STEP = 0.2f
    }
}
