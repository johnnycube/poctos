package io.github.johnnycube.poctos.feature.logs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.johnnycube.poctos.domain.model.LogMarker
import io.github.johnnycube.poctos.feature.logs.resources.Res
import io.github.johnnycube.poctos.feature.logs.resources.logs_dropped
import io.github.johnnycube.poctos.feature.logs.resources.logs_jump
import io.github.johnnycube.poctos.feature.logs.resources.logs_jump_description
import io.github.johnnycube.poctos.feature.logs.resources.logs_marker_followed_again
import io.github.johnnycube.poctos.feature.logs.resources.logs_marker_skipped
import io.github.johnnycube.poctos.feature.logs.resources.logs_new_lines
import io.github.johnnycube.poctos.feature.logs.resources.logs_open_line
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.QuietFocus
import io.github.johnnycube.poctos.ui.keys.focusAfter
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.quietFocus
import io.github.johnnycube.poctos.ui.keys.rememberFocusGiver
import io.github.johnnycube.poctos.ui.layout.denseRow
import io.github.johnnycube.poctos.ui.layout.listEndRoom
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

const val LOG_LIST_TAG = "log-list"
const val FOLLOW_PILL_TAG = "log-follow-pill"

internal fun logRowTag(key: Long): String = "log:$key"

/** Longest part of a line one row draws. The sheet shows all of it; a 16 KiB line must not be laid out on every frame. */
internal const val ROW_LENGTH: Int = 2_000

private const val DROPPED_KEY = "dropped"

/** About two cells of the terminal face. */
private val HANGING_INDENT = 1.2.em

/** Key of the spacer after the last row: following scrolls to it, so a tall wrapped last line shows its end. */
private const val END_KEY = "end"

/**
 * The log, oldest line first and the newest at the bottom, as pock8s's. While following, every batch scrolls to the end.
 * Scrolling towards older lines by hand pauses follow; the pill counts what arrived since and jumps back, and so does
 * scrolling to the very end or the toolbar's Follow. Only user input pauses: the list's own scrolling never reaches the
 * nested scroll connection. With wrap off, the whole list scrolls sideways as one.
 *
 * For a keyboard the log is one stop: Tab enters it at the first line on the screen and leaves it from any line, or a
 * log of 5,000 lines would stand between the toolbar and everything after it. Inside, the arrow keys go from line to
 * line. A line that has the focus pauses follow, as scrolling back does, or the next batch would carry it out of view;
 * so does a line that a screen reader is on. A full buffer lets go of its oldest lines all the same: the one line that
 * is being read stays, above the note of the missing lines, for as long as the focus or the reader is on it and the log does
 * not follow. Without it a screen reader would be sent to the title, and then again with each line it was put on. The log
 * goes to that line only if it was in sight: who scrolled on from it stays where they are.
 *
 * [place]: the line at the top, which a list that comes back while paused begins with.
 */
@Composable
internal fun LogList(
    state: LogsState,
    onIntent: (LogsIntent) -> Unit,
    wrap: Boolean,
    listState: LazyListState,
    place: LogPlace,
) {
    // Set at once on the user's scroll, before the ViewModel's state comes back, so a batch in between does not pull the
    // list back to the end under the user's finger.
    var pausedHere by remember { mutableStateOf(false) }
    // The line the keyboard or the screen reader is on, or was last. A new filter begins without one, and so does following.
    var held by remember(state.filter) { mutableStateOf<LogRow.Line?>(null) }
    // The line with the focus, also while its own sheet has it, which gives it back.
    var focused by remember { mutableStateOf<Long?>(null) }
    // Follow from the toolbar or the restored state ends a pause made here.
    LaunchedEffect(state.following) {
        if (!state.following) return@LaunchedEffect
        pausedHere = false
        held = null
    }
    val following = state.following && !pausedHere
    val currentIntent by rememberUpdatedState(onIntent)
    val currentFollowing by rememberUpdatedState(following)
    val connection = remember(listState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && currentFollowing) {
                    pausedHere = true
                    currentIntent(LogsIntent.Pause)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val towardsEnd = consumed.y + available.y < 0f
                if (source == NestedScrollSource.UserInput && towardsEnd && !currentFollowing && !listState.canScrollForward) {
                    pausedHere = false
                    currentIntent(LogsIntent.Follow)
                }
                return Offset.Zero
            }
        }
    }
    val dropped = state.dropped > 0 && state.filter.isBlank()
    val giver = rememberFocusGiver()
    val oldest = state.rows.firstOrNull()?.key
    val kept = held?.takeIf { line ->
        !following && oldest != null && line.key < oldest &&
            (focused == line.key || state.selected?.key == line.key || giver.readerIsOn(logRowTag(line.key)))
    }
    // Null is the note of the dropped lines, where they are missing. All in one block of the list: a line that moves into
    // another one is a new control, which the screen reader is not on.
    val rows = remember(state.rows, kept, dropped) {
        listOfNotNull(kept) + (if (dropped) listOf(null) else emptyList<LogRow?>()) + state.rows
    }
    val end = rows.size
    KeepsPlace(listState, place, rows, restores = !state.following)
    DisposableEffect(kept?.key) {
        // Before the new rows are laid out: what is at the top now went, and the line would go with it.
        if (kept != null && listState.shows(kept.key)) listState.requestScrollToItem(0)
        onDispose {}
    }
    val room = listEndRoom(least = 8.dp)
    LaunchedEffect(following, state.rows.lastOrNull()?.key, end, room) {
        if (!following) return@LaunchedEffect
        // Again when the height changes: a list keeps its first line then, and the keyboard would cover the newest ones. And when
        // the room does: it comes back only once the keyboard is gone, and by then the height has stopped changing.
        snapshotFlow { listState.layoutInfo.viewportSize.height }.collect { listState.scrollToItem(end) }
    }
    val highlight = remember(state.filter) {
        state.filter.trim().takeIf { it.isNotEmpty() }?.let { Regex(Regex.escape(it), RegexOption.IGNORE_CASE) }
    }
    val scope = rememberCoroutineScope()
    val modes = LocalInputModeManager.current
    val pause = {
        if (currentFollowing) {
            pausedHere = true
            currentIntent(LogsIntent.Pause)
        }
    }
    val lineFocused: (LogRow.Line) -> Unit = { row ->
        held = row
        focused = row.key
        if (modes.inputMode == InputMode.Keyboard) pause()
    }
    val currentSelected by rememberUpdatedState(state.selected?.key)
    val lineLeft: (LogRow.Line) -> Unit = { row ->
        // Not for the line's own sheet, which gives the focus back.
        if (focused == row.key && currentSelected != row.key) focused = null
    }
    // A screen reader opened the line: the sheet gives it the focus when it closes.
    LaunchedEffect(state.selected?.key) { state.selected?.let { if (held?.key == it.key) focused = it.key } }
    val before = remember { QuietFocus() }
    val after = remember { QuietFocus() }
    val focus = LocalFocusManager.current
    val lineKeys: (KeyEvent) -> Boolean = keys@{ event ->
        val direction = when (event.key) {
            Key.Tab, Key.DirectionDown, Key.DirectionUp -> {
                val back = if (event.key == Key.Tab) event.isShiftPressed else event.key == Key.DirectionUp
                if (back) FocusDirection.Previous else FocusDirection.Next
            }
            else -> return@keys false
        }
        if (event.type == KeyEventType.KeyDown) {
            if (event.key == Key.Tab) (if (event.isShiftPressed) before else after).request()
            focus.moveFocus(direction)
        }
        true
    }
    val firstLine = remember(rows) { rows.firstOrNull { it is LogRow.Line }?.key }
    val lastLine = remember(rows) { rows.lastOrNull { it is LogRow.Line }?.key }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.quietFocus(before))
        BoxWithConstraints(Modifier.fillMaxSize().nestedScroll(connection)) {
            val viewport = maxWidth
            val sideways = if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())
            Box(Modifier.fillMaxSize().then(sideways)) {
                LazyColumn(Modifier.fillMaxHeight().widthIn(min = viewport).testTag(LOG_LIST_TAG), state = listState) {
                    items(rows, key = { it?.key ?: DROPPED_KEY }, contentType = { if (it is LogRow.Line) 0 else 1 }) { row ->
                        val rowModifier = Modifier.widthIn(min = viewport).fillMaxWidth()
                        when (row) {
                            is LogRow.Line -> {
                                val keys = Modifier.onPreviewKeyEvent { event ->
                                    // An arrow at an end of the log is taken and does nothing, as in the member list.
                                    val end = (event.key == Key.DirectionUp && row.key == firstLine) ||
                                        (event.key == Key.DirectionDown && row.key == lastLine)
                                    end || lineKeys(event)
                                }
                                val focused = Modifier
                                    .onFocusChanged { if (it.isFocused) lineFocused(row) else lineLeft(row) }
                                    .focusAfter(state.selected?.key == row.key)
                                val read = {
                                    held = row
                                    pause()
                                }
                                LineRow(
                                    row,
                                    wrap,
                                    highlight,
                                    onIntent,
                                    rowModifier.focusPlace(logRowTag(row.key), onReader = read).then(keys).then(focused),
                                )
                            }
                            is LogRow.Marker -> Note(markerText(row.marker), wrap, rowModifier.testTag(logRowTag(row.key)))
                            null -> Note(
                                pluralStringResource(Res.plurals.logs_dropped, state.dropped.toInt(), state.dropped, state.maxLines),
                                wrap,
                                rowModifier,
                            )
                        }
                    }
                    item(key = END_KEY) { Spacer(Modifier.height(room)) }
                }
            }
        }
        Box(Modifier.quietFocus(after))
        if (!following) {
            FollowPill(
                state.newLines,
                onClick = {
                    pausedHere = false
                    // The pill goes: the next Tab goes on from where it was.
                    if (modes.inputMode == InputMode.Keyboard) after.request()
                    onIntent(LogsIntent.Follow)
                    scope.launch { listState.scrollToItem(end) }
                },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            )
        }
    }
}

/** Whether the row [key] was in sight in the last layout; the one with the focus is laid out also where nobody sees it. */
private fun LazyListState.shows(key: Long): Boolean = layoutInfo.run {
    visibleItemsInfo.any { it.key == key && it.offset < viewportEndOffset && it.offset + it.size > viewportStartOffset }
}

/**
 * The line at the top of a log that does not follow, for as long as the log is open: [key], and how far it is scrolled.
 * The lock takes the screen and its list with it, and the rows come a moment after the screen.
 */
class LogPlace {
    internal var key: Long? = null
    internal var offset: Int = 0

    internal fun forget() {
        key = null
        offset = 0
    }
}

/** A list that comes back begins at [place], or at the oldest line left if that one is no longer kept. */
@Composable
private fun KeepsPlace(list: LazyListState, place: LogPlace, rows: List<LogRow?>, restores: Boolean) {
    DisposableEffect(list, place) {
        val key = place.key
        if (restores && key != null) {
            val index = rows.indexOfFirst { it != null && it.key >= key }
            if (index >= 0) list.requestScrollToItem(index, if (rows[index]?.key == key) place.offset else 0)
        }
        onDispose {}
    }
    LaunchedEffect(list, place) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.firstOrNull { it.key is Long } }.collect { first ->
            if (first == null) return@collect
            place.key = first.key as Long
            place.offset = -first.offset
        }
    }
}

/**
 * A line of the node, in the terminal face: untrusted, cut for the row at [ROW_LENGTH], opened whole by a tap. A wrapped
 * line hangs its continuation by [HANGING_INDENT], so where one line ends and the next begins stays visible.
 *
 * Its target is as high as its text, about 20 dp, and not the 48 dp of every other one, unless the user chose large rows
 * ([denseRow]): a log is read as a page, and at 48 dp a phone shows a dozen lines. The spec says so under "Logs", the site
 * under "Touch targets".
 */
@Composable
private fun LineRow(row: LogRow.Line, wrap: Boolean, highlight: Regex?, onIntent: (LogsIntent) -> Unit, modifier: Modifier) {
    val open = stringResource(Res.string.logs_open_line)
    val terminal = PoctosTheme.type.terminal
    val style = remember(terminal, wrap) { if (wrap) terminal.copy(textIndent = TextIndent(restLine = HANGING_INDENT)) else terminal }
    Row(
        modifier
            .focusRing(PoctosTheme.colors.accent, RectangleShape, outset = 0.dp)
            .clickable(onClickLabel = open, role = Role.Button) { onIntent(LogsIntent.OpenLine(row)) }
            .denseRow(2.dp)
            .padding(horizontal = Dimensions.ScreenInset),
    ) {
        UntrustedText(
            row.line.text,
            if (wrap) Modifier.weight(1f) else Modifier,
            style = style,
            maxLength = ROW_LENGTH,
            maxLines = if (wrap) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Clip,
            highlight = highlight,
        )
    }
}

/** A note of the app between the lines: muted, with the info glyph, in the app's face, so it never reads as the log's. */
@Composable
private fun Note(text: String, wrap: Boolean, modifier: Modifier) {
    val muted = PoctosTheme.colors.textMuted
    Row(
        modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(PoctosIcons.Info, contentDescription = null, tint = muted, modifier = Modifier.size(14.dp.scaledLikeText()))
        Text(
            text,
            if (wrap) Modifier.weight(1f) else Modifier,
            style = MaterialTheme.typography.bodySmall,
            color = muted,
            maxLines = if (wrap) Int.MAX_VALUE else 1,
        )
    }
}

@Composable
private fun markerText(marker: LogMarker): String = when (marker) {
    LogMarker.FollowedAgain -> stringResource(Res.string.logs_marker_followed_again)
    is LogMarker.Skipped -> pluralStringResource(Res.plurals.logs_marker_skipped, marker.count, marker.count)
}

/** Floats over the log as the primary action it is there: the accent edge and its tint, on an opaque ground. */
@Composable
private fun FollowPill(newLines: Int, onClick: () -> Unit, modifier: Modifier) {
    val colors = PoctosTheme.colors
    val shape = RoundedCornerShape(24.dp)
    val description = stringResource(Res.string.logs_jump_description)
    Surface(
        shape = shape,
        color = colors.primaryFill.compositeOver(colors.raised),
        contentColor = colors.text,
        border = BorderStroke(1.dp, colors.accent),
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Row(
            Modifier
                .focusPlace(FOLLOW_PILL_TAG)
                .focusRing(colors.accent, shape)
                .clip(shape)
                .clickable(onClickLabel = description, role = Role.Button, onClick = onClick)
                .heightIn(min = Dimensions.MinTouchTarget)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(PoctosIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(18.dp.scaledLikeText()))
            Text(
                if (newLines > 0) {
                    pluralStringResource(Res.plurals.logs_new_lines, newLines, newLines)
                } else {
                    stringResource(Res.string.logs_jump)
                },
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
