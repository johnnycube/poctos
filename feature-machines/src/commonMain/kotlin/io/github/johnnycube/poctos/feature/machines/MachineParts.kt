package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlin.math.roundToInt

/**
 * The machine's sections in the order of one column: what is wrong first, so a failed service is not below the buttons that reboot
 * the machine, and the writes last, after everything that reads.
 */
internal enum class MachinePart {
    STATUS,
    SERVICES,
    ETCD,
    RESOURCES,
    VERSION,
    AREAS,
    LOGS,
    ACTIONS,
    ;

    companion object {
        /** In two columns: what the machine is, and beside it what runs on it, which is in sight there anyway. */
        val First = listOf(STATUS, VERSION, RESOURCES, AREAS, LOGS, ACTIONS)
        val Second = listOf(SERVICES, ETCD)
    }
}

/**
 * Where the user reads, over a resize between one and two columns, whose sections stand in another order, so that the same scroll
 * offset would be another place. Kept is the section at the top of the column that was scrolled last, and how far into it.
 */
@Stable
internal class PartsPlace(private var columns: Int = 0, private var part: MachinePart = MachinePart.STATUS, private var into: Int = 0) {
    private class Bounds(val top: Int, val height: Int)

    private val bounds = mutableMapOf<MachinePart, Bounds>()

    fun placed(part: MachinePart, top: Int, height: Int) {
        bounds[part] = Bounds(top, height)
    }

    fun gone(part: MachinePart) {
        bounds -= part
    }

    /** [scroll] of a column of [parts]: above its first section, as at a failure on top of it, counts as before that one. */
    private fun read(parts: List<MachinePart>, scroll: Int) {
        val present = parts.filter { it in bounds }
        part = present.lastOrNull { bounds.getValue(it).top <= scroll } ?: present.firstOrNull() ?: return
        into = scroll - bounds.getValue(part).top
    }

    /** The scroll that shows the kept place; null when its section is not on the screen. A section can be shorter in the other width. */
    private fun scroll(): Int? = bounds[part]?.let { (it.top + into.coerceAtMost(it.height)).coerceAtLeast(0) }

    /** Goes back to the place when the sections were laid out in another number of columns, then follows where the user scrolls. */
    suspend fun follow(first: ScrollState, second: ScrollState?) {
        val now = if (second == null) 1 else 2
        if (columns != 0 && columns != now) {
            // The sections get their new places in this frame's layout.
            withFrameNanos {}
            scroll()?.let { place ->
                val inSecond = second != null && part in MachinePart.Second
                (if (inSecond) second else first).scrollTo(place)
                // The other column starts at its top: its old offset was one of another order.
                if (second != null) (if (inSecond) first else second).scrollTo(0)
            }
        }
        columns = now
        val firstParts = if (second == null) MachinePart.entries else MachinePart.First
        merge(
            snapshotFlow { first.value }.drop(1).map { firstParts to it },
            snapshotFlow { second?.value ?: 0 }.drop(1).map { MachinePart.Second to it },
        ).collect { (parts, scroll) -> read(parts, scroll) }
    }

    companion object {
        val Saver: Saver<PartsPlace, Any> = listSaver(
            save = { listOf(it.columns, it.part.ordinal, it.into) },
            restore = { (columns, part, into) -> PartsPlace(columns, MachinePart.entries[part], into) },
        )
    }
}

/** The place in the machine, saved. [columns] is 0 while there are no sections to read. */
@Composable
internal fun rememberPartsPlace(columns: Int, first: ScrollState, second: ScrollState): PartsPlace {
    val place = rememberSaveable(saver = PartsPlace.Saver) { PartsPlace() }
    LaunchedEffect(place, columns) {
        if (columns > 0) place.follow(first, second.takeIf { columns == 2 })
    }
    return place
}

/** A section of a column, which tells [place] where in it it stands. */
@Composable
internal fun PlacedPart(part: MachinePart, place: PartsPlace, content: @Composable () -> Unit) {
    DisposableEffect(part, place) { onDispose { place.gone(part) } }
    Box(Modifier.onGloballyPositioned { place.placed(part, it.positionInParent().y.roundToInt(), it.size.height) }) { content() }
}
