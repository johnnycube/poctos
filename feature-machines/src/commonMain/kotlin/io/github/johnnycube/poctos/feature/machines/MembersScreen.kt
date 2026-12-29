package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.machine_control_plane
import io.github.johnnycube.poctos.feature.machines.resources.machine_unknown_type
import io.github.johnnycube.poctos.feature.machines.resources.machine_worker
import io.github.johnnycube.poctos.feature.machines.resources.members_column_addresses
import io.github.johnnycube.poctos.feature.machines.resources.members_column_hostname
import io.github.johnnycube.poctos.feature.machines.resources.members_column_role
import io.github.johnnycube.poctos.feature.machines.resources.members_column_status
import io.github.johnnycube.poctos.feature.machines.resources.members_column_version
import io.github.johnnycube.poctos.feature.machines.resources.members_denied
import io.github.johnnycube.poctos.feature.machines.resources.members_denied_title
import io.github.johnnycube.poctos.feature.machines.resources.members_empty
import io.github.johnnycube.poctos.feature.machines.resources.members_empty_title
import io.github.johnnycube.poctos.feature.machines.resources.members_failure_of
import io.github.johnnycube.poctos.feature.machines.resources.members_last_answer
import io.github.johnnycube.poctos.feature.machines.resources.members_loading
import io.github.johnnycube.poctos.feature.machines.resources.members_no_answer_yet
import io.github.johnnycube.poctos.feature.machines.resources.members_refresh_failed
import io.github.johnnycube.poctos.feature.machines.resources.members_refreshing
import io.github.johnnycube.poctos.feature.machines.resources.members_sort
import io.github.johnnycube.poctos.feature.machines.resources.members_sort_title
import io.github.johnnycube.poctos.feature.machines.resources.members_status_loading
import io.github.johnnycube.poctos.feature.machines.resources.members_status_reason
import io.github.johnnycube.poctos.feature.machines.resources.members_title
import io.github.johnnycube.poctos.feature.machines.resources.refresh
import io.github.johnnycube.poctos.feature.machines.resources.refresh_members
import io.github.johnnycube.poctos.feature.machines.resources.sort_choose_again
import io.github.johnnycube.poctos.feature.machines.resources.sort_not_sorted
import io.github.johnnycube.poctos.feature.machines.resources.sort_sorted_ascending
import io.github.johnnycube.poctos.feature.machines.resources.sort_sorted_descending
import io.github.johnnycube.poctos.ui.activity.ActivityBar
import io.github.johnnycube.poctos.ui.activity.ActivitySpinner
import io.github.johnnycube.poctos.ui.activity.ButtonProgress
import io.github.johnnycube.poctos.ui.activity.Skeleton
import io.github.johnnycube.poctos.ui.activity.SkeletonBlock
import io.github.johnnycube.poctos.ui.activity.SkeletonLine
import io.github.johnnycube.poctos.ui.chips.RowAction
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.chips.opensBeside
import io.github.johnnycube.poctos.ui.empty.EmptyState
import io.github.johnnycube.poctos.ui.failure.FailureAction
import io.github.johnnycube.poctos.ui.failure.failureShort
import io.github.johnnycube.poctos.ui.failure.machineName
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.PlacesInList
import io.github.johnnycube.poctos.ui.keys.focusAfter
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.offersKeys
import io.github.johnnycube.poctos.ui.keys.rememberLeaving
import io.github.johnnycube.poctos.ui.keys.screenTitle
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.layout.ScrollAwayHeader
import io.github.johnnycube.poctos.ui.layout.TitleWithActions
import io.github.johnnycube.poctos.ui.layout.aboveKeyboard
import io.github.johnnycube.poctos.ui.layout.listEndRoom
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.spoken.AnnouncerHost
import io.github.johnnycube.poctos.ui.spoken.rememberAnnouncer
import io.github.johnnycube.poctos.ui.status.StatusBadge
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.status.statusWord
import io.github.johnnycube.poctos.ui.text.EXPANDABLE_MAX_LENGTH
import io.github.johnnycube.poctos.ui.text.NAME_LINES
import io.github.johnnycube.poctos.ui.text.UntrustedString
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

object MembersTags {
    const val LIST = "members-list"
    const val REFRESH = "members-refresh"
    const val AUTO_REFRESH = "members-auto-refresh"
    const val HEADER = "members-header"
    const val SORT = "members-sort"
    const val EMPTY = "members-empty"
    const val DENIED = "members-denied"
    const val REFRESH_FAILED = "members-refresh-failed"

    fun member(hostname: String): String = "member-$hostname"

    fun header(column: MemberColumn): String = "members-header-${column.name.lowercase()}"

    fun sortChoice(column: MemberColumn): String = "members-sort-${column.name.lowercase()}"
}

/**
 * The machines of a cluster, stateless. A machine shows its hostname, its role, its addresses and Talos version, and its
 * own status: an answer, a spinner while asked, or that node's failure. Pull down or tap refresh to ask again; with
 * auto refresh on, the screen asks every 30 seconds while it is open.
 *
 * As pock8s's resource list (spec, "Member list"): rows of three lines on a phone, with a sort control above them; a
 * table with a header to sort by where the list has the room, which is decided by the width the list itself gets
 * ([MembersPresentation]). So a medium window shows the table, and the rows again while a machine is open beside the
 * list; an expanded one shows the table with every column.
 *
 * [listState] is hoisted so the caller can keep the scroll position; rows and table share it, so a resize that switches
 * between them keeps the place.
 */
@Composable
fun MembersScreen(
    state: MembersState,
    onIntent: (MembersIntent) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    var choosingSort by rememberSaveable { mutableStateOf(false) }
    AutoRefresh(state.polls) { onIntent(MembersIntent.Poll) }
    val asked = remember { AskedRefresh() }
    val announcer = rememberAnnouncer()
    val refresh = {
        asked.ask(state.answers)
        onIntent(MembersIntent.Refresh)
    }
    // Until every machine answered the health is of some of them only.
    val asking = (state.health?.asking ?: 0) > 0
    val busy = state.loading || state.refreshing || asking
    RefreshAnswer(asked, announcer, busy, state.answers, healthVerdict(state), stringResource(Res.string.members_refreshing))
    val layout = LocalLayoutClass.current
    val fontScale = LocalDensity.current.fontScale
    val leaving = rememberLeaving()
    val newSort = remember { NewSort() }
    ShowsItsTop(newSort, state.sort, listState)
    val sortBy: (MemberColumn) -> Unit = { column ->
        newSort.chosen = true
        onIntent(MembersIntent.SortBy(column))
    }
    // The arrow keys move between the rows, which answer them themselves.
    val keys = buildMap<AppKey, (() -> Unit)?> {
        put(AppKey.REFRESH) { refresh() }
        if (state.rows.size > 1) {
            put(AppKey.PREVIOUS_MACHINE, null)
            put(AppKey.NEXT_MACHINE, null)
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().offersKeys(keys)) {
        val presentation = MembersPresentation.of(layout, maxWidth, fontScale)
        ScrollAwayHeader(
            onRefresh = refresh,
            header = {
                TitleWithActions(
                    title = {
                        Text(
                            stringResource(Res.string.members_title),
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.screenTitle(),
                        )
                    },
                    actions = {
                        val of = stringResource(Res.string.refresh_members)
                        AutoRefreshToggle(
                            state.autoRefresh,
                            { onIntent(MembersIntent.AutoRefresh(it)) },
                            of,
                            Modifier.focusPlace(MembersTags.AUTO_REFRESH),
                            paused = state.autoRefreshPaused,
                        )
                        RefreshAction(of, MembersTags.REFRESH, refresh)
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    note = answersAge(state.answeredAt),
                )
                if (state.autoRefreshPaused) {
                    AutoRefreshPaused(Modifier.padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, bottom = 6.dp))
                }
                if (state.failure != null && state.rows.isNotEmpty()) RefreshFailed()
                // A table sorts by its header; rows have none, so a line above them offers the same choice. Not in the title,
                // whose actions do not wrap: three of them leave no room for a phone's title at a large font size.
                if (presentation == MembersPresentation.ROWS && state.rows.size > 1) {
                    SortAction(
                        state.sort,
                        Modifier.padding(start = Dimensions.ScreenInset - SortActionInset).focusAfter(choosingSort),
                    ) { choosingSort = true }
                }
                ActivityBar(
                    active = state.loading || state.refreshing,
                    description = stringResource(if (state.loading) Res.string.members_loading else Res.string.members_refreshing),
                    announced = state.loading,
                )
            },
        ) {
            // Beside a machine the keyboard that the sheet of a reboot or a shutdown opens lies over this pane too.
            Box(Modifier.fillMaxSize().aboveKeyboard()) {
                AnnouncerHost(announcer)
                val failure = state.failure
                when {
                    // Scrolls: a long failure at a large font size is taller than a phone, and it is shown whole.
                    // The notices about the talosconfig stay below it: an expired certificate is often why the list failed.
                    // Not allowed is no fault to retry away and no empty list: its own block says so, as pock8s's
                    // forbidden list does, with the role that reads and the server's words.
                    failure is TalosFailure.PermissionDenied && state.rows.isEmpty() ->
                        // Centred in the space it has, as pock8s's StateBlock; it scrolls when it does not fit.
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            Column(
                                Modifier.fillMaxWidth().heightIn(min = maxHeight).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Forbidden(failure, retrying = state.refreshing, onRetry = refresh)
                                if (state.certificates.isNotEmpty() || state.unusableEntries.isNotEmpty()) ClusterNotices(state)
                            }
                        }
                    failure != null && state.rows.isEmpty() -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        FailureBlock(
                            failure,
                            onRetry = refresh,
                            onResolve = { onIntent(MembersIntent.Resolve) },
                            modifier = Modifier.padding(Dimensions.ScreenInset),
                            retrying = state.refreshing,
                        )
                        if (state.certificates.isNotEmpty() || state.unusableEntries.isNotEmpty()) ClusterNotices(state)
                    }
                    state.loading -> MembersSkeleton()
                    // An empty list stays live while it asks again: its Refresh shows the progress.
                    // A refresh changes nothing of the rows but what it finds: they stay as they are, to be read and opened.
                    else -> MemberList(state, onIntent, sortBy, refresh, listState, presentation, leaving)
                }
            }
        }
        // Also over the table, when the window turned while it was open: it offers the same columns as the header.
        if (choosingSort) {
            SortChoice(state.sort, layout, onChoose = sortBy, onDismiss = { choosingSort = false })
        }
    }
}

/**
 * In the header, so it is in sight wherever the list stands: the failure itself, which can be long, leads the list. A screen
 * reader hears of the failure from [RefreshAnswer].
 */
@Composable
private fun RefreshFailed() = Row(
    Modifier
        .padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, bottom = 6.dp)
        .testTag(MembersTags.REFRESH_FAILED),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.Top,
) {
    StatusGlyph(HealthState.UNKNOWN, Modifier.padding(top = 1.dp))
    Text(stringResource(Res.string.members_refresh_failed), style = MaterialTheme.typography.bodySmall)
}

/**
 * The member list refused for the certificate's roles: its own block, never an empty list (as pock8s's forbidden
 * list), with the warning glyph and its word, the role that reads, the server's own words as untrusted text (nothing
 * hidden), and Retry for a talosconfig replaced meanwhile, busy while it asks.
 */
@Composable
private fun Forbidden(failure: TalosFailure.PermissionDenied, retrying: Boolean, onRetry: () -> Unit) {
    val word = statusWord(HealthState.WARNING)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Dimensions.ScreenInset, vertical = 24.dp).testTag(MembersTags.DENIED),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StatusGlyph(HealthState.WARNING, Modifier.semantics { contentDescription = word }, size = 32.dp)
        Column(
            Modifier.widthIn(max = ForbiddenMaxWidth),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(Res.string.members_denied_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(stringResource(Res.string.members_denied), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            UntrustedText(
                failure.message,
                style = PoctosTheme.type.monoSmall.copy(textAlign = TextAlign.Center),
                color = PoctosTheme.colors.textMuted,
                maxLines = Int.MAX_VALUE,
                allowLineBreaks = true,
                maxLength = EXPANDABLE_MAX_LENGTH,
            )
            FailureAction(failure, onRetry = onRetry, onResolve = {}, retrying = retrying)
        }
    }
}

/** pock8s's forbidden block is as wide. */
private val ForbiddenMaxWidth = 480.dp

/**
 * How the member list is drawn. pock8s picks its presentation by the window size class and whether its detail pane is
 * open; poctos asks the width the list gets, because its list pane beside a machine is narrower than pock8s's (38 % of
 * an expanded window against 58 %): about 450 dp on a 1280 dp tablet, where four columns would break every name. The
 * widths grow with the font size, so twice the size on a medium window falls back to the rows, which hold it.
 */
internal enum class MembersPresentation(val columns: List<MemberColumn>) {
    ROWS(emptyList()),

    /** The table without the version, which is mostly the same on every machine. */
    TABLE(listOf(MemberColumn.STATUS, MemberColumn.HOSTNAME, MemberColumn.ROLE, MemberColumn.ADDRESSES)),
    WIDE_TABLE(MemberColumn.entries),
    ;

    companion object {
        /** Room for four columns: a status, a hostname of about 16 characters, a role and an IPv4 address. */
        val TableMinWidth = 520.dp

        /** Room for the version as well; the expanded breakpoint. */
        val WideTableMinWidth = 840.dp

        fun of(layout: LayoutClass, width: Dp, fontScale: Float): MembersPresentation {
            val scale = fontScale.coerceAtLeast(1f)
            return when {
                layout == LayoutClass.COMPACT -> ROWS
                width >= WideTableMinWidth * scale -> WIDE_TABLE
                width >= TableMinWidth * scale -> TABLE
                else -> ROWS
            }
        }
    }
}

@Composable
private fun MemberList(
    state: MembersState,
    onIntent: (MembersIntent) -> Unit,
    onSort: (MemberColumn) -> Unit,
    onRefresh: () -> Unit,
    listState: LazyListState,
    presentation: MembersPresentation,
    leaving: (String) -> Unit,
) {
    val columns = presentation.columns
    val focus = LocalFocusManager.current
    val rowFocus = remember { RowFocus() }
    val notices = state.certificates.isNotEmpty() || state.unusableEntries.isNotEmpty() || state.versionSkew.isNotEmpty() ||
        state.health != null || state.shownBridge != null
    val header = columns.isNotEmpty() && state.rows.isNotEmpty()
    PlacesInList(listState) { key ->
        if (key.startsWith(NoticeTags.FINDING)) return@PlacesInList (if (state.failure != null) 1 else 0).takeIf { state.health != null }
        val above = listOf(state.failure != null, notices, header).count { it }
        state.rowKeys.indexOf(key).takeIf { it >= 0 }?.let { above + it }
    }
    ShowsItsFailure(state.failure != null, listState)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The empty state stands in the middle of the list, as pock8s's does; below notices it follows them.
        val emptyHeight = if (notices) 0.dp else maxHeight - ListBottomPadding
        val room = if (notices || state.rows.isNotEmpty()) listEndRoom(least = ListBottomPadding) else ListBottomPadding
        LazyColumn(
            Modifier.fillMaxSize().testTag(MembersTags.LIST),
            state = listState,
            contentPadding = PaddingValues(bottom = room),
        ) {
            state.failure?.let { failure ->
                item(key = "failure") {
                    FailureBlock(
                        failure,
                        onRetry = onRefresh,
                        onResolve = { onIntent(MembersIntent.Resolve) },
                        modifier = Modifier.padding(Dimensions.ScreenInset),
                    )
                }
            }
            // What the list says about the cluster scrolls away with it, so on a phone the machines are one swipe off.
            if (notices) {
                item(key = "notices") {
                    ClusterNotices(
                        state,
                        onOpenPock8s = { onIntent(MembersIntent.OpenInPock8s) },
                        onOpen = { member, place ->
                            leaving(place)
                            onIntent(MembersIntent.Open(member))
                        },
                    )
                    HorizontalDivider(color = PoctosTheme.colors.line)
                }
            }
            // The header stays at the top while the rows scroll under it, so a column can be sorted from anywhere.
            if (header) {
                stickyHeader(key = "header") {
                    Column(Modifier.background(PoctosTheme.colors.canvas)) {
                        TableHeader(columns, state.sort, onSort = onSort)
                        HorizontalDivider(color = PoctosTheme.colors.line)
                    }
                }
            }
            if (state.rows.isEmpty() && state.failure == null) {
                item(key = "empty") {
                    Box(
                        Modifier.fillParentMaxWidth().heightIn(min = emptyHeight).testTag(MembersTags.EMPTY),
                        contentAlignment = if (notices) Alignment.TopCenter else Alignment.Center,
                    ) {
                        EmptyState(
                            PoctosIcons.Cluster,
                            stringResource(Res.string.members_empty_title),
                            stringResource(Res.string.members_empty),
                        ) {
                            // Busy while it asks again, so a tap on an empty list is seen to do something.
                            RowAction(onClick = onRefresh, busy = state.refreshing) {
                                ButtonProgress(state.refreshing) { Text(stringResource(Res.string.refresh)) }
                            }
                        }
                    }
                }
            }
            itemsIndexed(state.rows, key = { index, _ -> state.rowKeys[index] }) { index, row ->
                val place = state.rowKeys[index]
                val selected = row.member.node == state.selectedNode
                val open = {
                    leaving(place)
                    onIntent(MembersIntent.Open(row.member))
                }
                val target = Modifier
                    .focusPlace(MembersTags.member(row.member.hostname), key = place)
                    .onFocusChanged { rowFocus.set(place, it.isFocused) }
                // The arrow keys move between rows, as between the lines of any list, and stop at its ends; Tab goes on.
                val ends = RowEnds(first = index == 0, last = index == state.rows.lastIndex)
                Column(Modifier.onPreviewKeyEvent { event -> arrowMovesFocus(event, focus, ends, rowFocus) }) {
                    val outdated = state.isOutdated(row)
                    if (columns.isEmpty()) {
                        MemberLine(row, outdated, selected, target, open)
                    } else {
                        TableRow(row, columns, outdated, selected, target, open)
                    }
                    HorizontalDivider(color = PoctosTheme.colors.line, modifier = Modifier.padding(start = Dimensions.ScreenInset))
                }
            }
        }
    }
}

/**
 * A failure comes in as the list's first item, and a list keeps its first visible item where it is: at the very top the
 * failure would land above the edge, unseen. So a list that stood at its top stays at its top. One scrolled to a machine
 * stays there; the header says that the refresh failed.
 */
@Composable
private fun ShowsItsFailure(failed: Boolean, list: LazyListState) {
    val shown = remember { booleanArrayOf(failed) }
    // After the composition and before the layout that would keep the place: the list still knows where it stood.
    SideEffect {
        if (failed && !shown[0] && !list.canScrollBackward) list.requestScrollToItem(0)
        shown[0] = failed
    }
}

/** Whether the next change of the order is one the user chose, and not a stored one that was read back. */
private class NewSort {
    var chosen = false
}

/**
 * A new order begins at its top, which is what it was chosen for. A list keeps its first visible item where it is, so without
 * this it stayed at the same machine, wherever that one stands now.
 */
@Composable
private fun ShowsItsTop(newSort: NewSort, sort: MemberSort, list: LazyListState) {
    val shown = remember { arrayOf(sort) }
    // Before the layout that would keep the place, as in [ShowsItsFailure].
    SideEffect {
        if (shown[0] == sort) return@SideEffect
        shown[0] = sort
        if (newSort.chosen) list.requestScrollToItem(0)
        newSort.chosen = false
    }
}

private data class RowEnds(val first: Boolean, val last: Boolean)

private val ListBottomPadding = 16.dp

/** The row that has the focus itself, not its "Show all". */
private class RowFocus {
    private var row: String? = null
    val onRow: Boolean get() = row != null

    fun set(key: String, focused: Boolean) {
        if (focused) {
            row = key
        } else if (row == key) {
            row = null
        }
    }
}

/**
 * An arrow key at an end of the list is taken and does nothing, so Up never leaves for the header nor Down for the pane.
 * It passes a row's "Show all", where only Tab stops.
 */
private fun arrowMovesFocus(event: KeyEvent, focus: FocusManager, ends: RowEnds, rows: RowFocus): Boolean {
    val direction = when {
        AppKey.NEXT_MACHINE.matches(event) -> if (ends.last) return true else FocusDirection.Next
        AppKey.PREVIOUS_MACHINE.matches(event) -> if (ends.first && rows.onRow) return true else FocusDirection.Previous
        else -> return false
    }
    if (event.type != KeyEventType.KeyDown) return true
    var moved = focus.moveFocus(direction)
    while (moved && !rows.onRow) moved = focus.moveFocus(direction)
    return true
}

@Composable
private fun MemberLine(row: MemberRow, outdated: Boolean, selected: Boolean, target: Modifier, onClick: () -> Unit) {
    val colors = PoctosTheme.colors
    val member = row.member
    val sentence = rowSentence(row, outdated)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dimensions.ListRowMinHeight)
            .then(target)
            .memberTarget(selected, onClick)
            .semantics { contentDescription = sentence }
            .padding(horizontal = Dimensions.ScreenInset, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Drawn only, as the cells of the table: the row says it all in its sentence, and a text left here would be said after it.
        Column(Modifier.weight(1f).clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // The hostname is what tells the rows apart: it wraps whole, and the machine type goes to the next line
            // when the two do not fit side by side.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                UntrustedText(machineName(member.hostname), style = PoctosTheme.type.mono, maxLines = NAME_LINES)
                Text(machineTypeText(member.machineType), style = MaterialTheme.typography.labelMedium, color = colors.textMuted)
            }
            UntrustedText(
                listOf(member.node, member.operatingSystem).filter { it.isNotBlank() }.joinToString(" · "),
                style = PoctosTheme.type.monoSmall,
                color = colors.textMuted,
                maxLines = detailLines(),
            )
            StatusCell(row, outdated)
        }
        Icon(
            PoctosIcons.ChevronRight,
            contentDescription = null,
            tint = colors.textMuted,
            modifier = Modifier.size(ChevronSize.scaledLikeText()),
        )
    }
}

/**
 * A member row as one target: the tint and the accent bar of a selection (the tint alone is about 1.3:1 against its
 * neighbours; the bar is the mark that does not need colour), the focus ring, and the tap that opens the machine.
 */
@Composable
private fun Modifier.memberTarget(selected: Boolean, onClick: () -> Unit): Modifier {
    val colors = PoctosTheme.colors
    return this
        .background(if (selected) colors.selected else Color.Transparent)
        .drawBehind { if (selected) drawRect(colors.accent, size = Size(SelectedBarWidth.toPx(), size.height)) }
        .opensBeside(selected)
        .focusRing(colors.accent, RectangleShape, outset = 0.dp)
        .clickable(role = Role.Button, onClick = onClick)
}

/**
 * The header of the table, as pock8s's: each column's name sorts by it, says how the list is sorted, and is announced
 * as a heading. The chevron of the sorted column shows the direction without relying on a colour.
 */
@Composable
private fun TableHeader(columns: List<MemberColumn>, sort: MemberSort, onSort: (MemberColumn) -> Unit) {
    val chevronRoom = ChevronGap + ChevronSize.scaledLikeText()
    Row(
        Modifier.fillMaxWidth().testTag(MembersTags.HEADER).padding(start = CellInset, end = Dimensions.ScreenInset + chevronRoom),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        columns.forEach { column ->
            val active = sort.column == column
            val state = stringResource(
                when {
                    !active -> Res.string.sort_not_sorted
                    sort.descending -> Res.string.sort_sorted_descending
                    else -> Res.string.sort_sorted_ascending
                },
            )
            val colors = PoctosTheme.colors
            Row(
                Modifier
                    .weight(weightOf(column, columns))
                    .heightIn(min = Dimensions.MinTouchTarget)
                    .focusRing(colors.accent, PoctosShapes.control, outset = 0.dp)
                    .clickable(role = Role.Button) { onSort(column) }
                    .semantics {
                        heading()
                        stateDescription = state
                    }
                    .focusPlace(MembersTags.header(column))
                    .padding(horizontal = CellGap / 2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    columnName(column),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) colors.text else colors.textMuted,
                    fontWeight = if (active) FontWeight.SemiBold else null,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (active) {
                    Icon(
                        if (sort.descending) PoctosIcons.ChevronDown else PoctosIcons.ChevronUp,
                        contentDescription = null,
                        tint = colors.text,
                        modifier = Modifier.size(16.dp.scaledLikeText()),
                    )
                }
            }
        }
    }
}

/**
 * One machine as a table row. It is one stop for a screen reader, read as one sentence with the name first (see
 * [rowSentence]); the cells below are drawn only. A failure's "Show all" stays a control of its own for the keyboard.
 */
@Composable
private fun TableRow(
    row: MemberRow,
    columns: List<MemberColumn>,
    outdated: Boolean,
    selected: Boolean,
    target: Modifier,
    onClick: () -> Unit,
) {
    val colors = PoctosTheme.colors
    val member = row.member
    val sentence = rowSentence(row, outdated)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dimensions.MinTouchTarget)
            .then(target)
            .memberTarget(selected, onClick)
            .semantics { contentDescription = sentence }
            .padding(start = CellInset, end = Dimensions.ScreenInset, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        columns.forEach { column ->
            Box(Modifier.weight(weightOf(column, columns)).padding(horizontal = CellGap / 2).clearAndSetSemantics {}) {
                when (column) {
                    MemberColumn.STATUS -> StatusCell(row, outdated, reasonLines = NAME_LINES)
                    MemberColumn.HOSTNAME -> UntrustedText(
                        machineName(member.hostname),
                        style = PoctosTheme.type.mono,
                        maxLines = NAME_LINES,
                    )
                    MemberColumn.ROLE -> Text(machineTypeText(member.machineType), style = MaterialTheme.typography.bodyMedium)
                    MemberColumn.ADDRESSES -> Column {
                        member.addresses.forEach { UntrustedText(it, style = PoctosTheme.type.monoSmall, maxLines = NAME_LINES) }
                    }
                    MemberColumn.VERSION -> UntrustedText(member.operatingSystem, style = PoctosTheme.type.monoSmall, maxLines = NAME_LINES)
                }
            }
        }
        Icon(
            PoctosIcons.ChevronRight,
            contentDescription = null,
            tint = colors.textMuted,
            modifier = Modifier.padding(start = ChevronGap).size(ChevronSize.scaledLikeText()),
        )
    }
}

/**
 * What a screen reader says for a machine, as a row or in the table: the hostname, the status with its reason, then the
 * rest, for example "talos-worker-2, Warning: nodeReady: kubelet is not healthy, worker, 10.20.0.22, Talos (v1.14.7)".
 * The app's own sentences lose their full stop, which a comma follows here. Text from the machine is said as it is
 * drawn, with its escapes ([UntrustedString]).
 */
@Composable
private fun rowSentence(row: MemberRow, outdated: Boolean): String {
    val member = row.member
    val now = when (val status = row.status) {
        NodeStatus.Loading -> stringResource(if (outdated) Res.string.members_no_answer_yet else Res.string.members_status_loading)
        is NodeStatus.Known -> statusWithReason(statusWord(status.verdict.state), status.verdict.reason)
        is NodeStatus.Failed -> statusWithReason(statusWord(status.shownState!!), failureShort(status.failure))
    }
    val status = if (outdated && row.status.isAnswer) stringResource(Res.string.members_last_answer, now) else now
    return listOfNotNull(
        spoken(machineName(member.hostname)),
        status,
        machineTypeText(member.machineType),
        member.addresses.takeIf { it.isNotEmpty() }?.joinToString(", ") { spoken(it) },
        spoken(member.operatingSystem).takeIf { it.isNotBlank() },
    ).joinToString(", ")
}

@Composable
private fun statusWithReason(word: String, reason: String?): String =
    if (reason.isNullOrBlank()) {
        word
    } else {
        // As long as Show all shows it: a node's failure carries up to 300 characters of the server's message.
        val said = spoken(reason, allowLineBreaks = true, maxLength = EXPANDABLE_MAX_LENGTH).removeSuffix(".")
        stringResource(Res.string.members_status_reason, word, said)
    }

internal fun spoken(value: String, allowLineBreaks: Boolean = false, maxLength: Int = UntrustedString.DEFAULT_MAX_LENGTH): String =
    UntrustedString.of(value, maxLength, allowLineBreaks).visibleText

@Composable
private fun columnName(column: MemberColumn): String = stringResource(
    when (column) {
        MemberColumn.STATUS -> Res.string.members_column_status
        MemberColumn.HOSTNAME -> Res.string.members_column_hostname
        MemberColumn.ROLE -> Res.string.members_column_role
        MemberColumn.ADDRESSES -> Res.string.members_column_addresses
        MemberColumn.VERSION -> Res.string.members_column_version
    },
)

/** The status and the name get the room; a failure's sentence wraps in its cell. The role and the version stay short. */
private fun weightOf(column: MemberColumn, columns: List<MemberColumn>): Float = when (column) {
    MemberColumn.STATUS -> if (MemberColumn.VERSION in columns) 2.2f else 1.8f
    MemberColumn.HOSTNAME -> if (MemberColumn.VERSION in columns) 2.0f else 1.8f
    MemberColumn.ROLE -> 1.1f
    MemberColumn.ADDRESSES -> 1.4f
    MemberColumn.VERSION -> 1.3f
}

/** The sort control above the rows: the column and the direction, the choice in a sheet. */
@Composable
private fun SortAction(sort: MemberSort, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val state = stringResource(if (sort.descending) Res.string.sort_sorted_descending else Res.string.sort_sorted_ascending)
    TextAction(
        stringResource(Res.string.members_sort, columnName(sort.column)),
        onClick,
        modifier.focusPlace(MembersTags.SORT).semantics { stateDescription = state },
        // After the label, as in pock8s: in front of it the chevron read as a caret that folds the list.
        trailing = {
            Icon(
                if (sort.descending) PoctosIcons.ChevronDown else PoctosIcons.ChevronUp,
                contentDescription = null,
                modifier = Modifier.padding(start = 4.dp).size(16.dp.scaledLikeText()),
            )
        },
    )
}

/**
 * The columns to sort by, in a sheet over the list. The chosen one has a check and its direction; choosing it again
 * turns the direction around, as a header does.
 */
@Composable
private fun SortChoice(sort: MemberSort, layout: LayoutClass, onChoose: (MemberColumn) -> Unit, onDismiss: () -> Unit) {
    val colors = PoctosTheme.colors
    Overlay(stringResource(Res.string.members_sort_title), OverlayPlacement.forPicker(layout), onDismiss) {
        Column(Modifier.selectableGroup().padding(bottom = 8.dp)) {
            MemberColumn.entries.forEach { column ->
                val chosen = column == sort.column
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = Dimensions.MinTouchTarget)
                        .focusRing(colors.accent, RectangleShape, outset = 0.dp)
                        .selectable(selected = chosen, role = Role.RadioButton) {
                            onChoose(column)
                            onDismiss()
                        }
                        .testTag(MembersTags.sortChoice(column))
                        .padding(horizontal = Dimensions.ScreenInset),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(20.dp.scaledLikeText())) {
                        if (chosen) {
                            Icon(
                                PoctosIcons.Check,
                                contentDescription = null,
                                tint = colors.text,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    // The direction goes below a name that leaves it no room, rather than break inside a word.
                    FlowRow(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(columnName(column), style = MaterialTheme.typography.bodyLarge)
                        if (chosen) {
                            val direction = stringResource(
                                if (sort.descending) Res.string.sort_sorted_descending else Res.string.sort_sorted_ascending,
                            )
                            Text(
                                stringResource(Res.string.sort_choose_again, direction),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCell(row: MemberRow, outdated: Boolean, reasonLines: Int = detailLines()) {
    if (outdated) return OutdatedStatus(row, reasonLines)
    when (val status = row.status) {
        NodeStatus.Loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ActivitySpinner(Modifier.size(14.dp.scaledLikeText()), color = PoctosTheme.colors.textMuted)
            Text(
                stringResource(Res.string.members_status_loading),
                style = MaterialTheme.typography.labelMedium,
                color = PoctosTheme.colors.textMuted,
            )
        }
        is NodeStatus.Known -> StatusBadge(status.verdict.state, reason = status.verdict.reason, reasonLines = reasonLines)
        is NodeStatus.Failed -> NodeFailure(status.failure, row.member)
    }
}

/** In few words, as the machine's own screen says the rest; what a server adds folds, the app's own few words never do. */
@Composable
private fun NodeFailure(failure: TalosFailure, member: ClusterMember) {
    val of = stringResource(Res.string.members_failure_of, spoken(machineName(member.hostname)))
    FailureLine(failure, folded = if (failure.gaveNoAnswer) null else Folded(2, of), text = failureShort(failure))
}

/**
 * A status from before a refresh that failed: the words of that answer, said to be old, with the glyph of what is not known,
 * whatever it was. A machine that gave no answer then either has nothing to look back on.
 */
@Composable
private fun OutdatedStatus(row: MemberRow, reasonLines: Int) {
    val status = row.status
    val words = when (status) {
        NodeStatus.Loading -> stringResource(Res.string.members_no_answer_yet)
        is NodeStatus.Known -> status.verdict.reason?.takeIf { it.isNotBlank() } ?: statusWord(status.verdict.state)
        is NodeStatus.Failed -> if (status.isAnswer) failureShort(status.failure) else return NodeFailure(status.failure, row.member)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusGlyph(HealthState.UNKNOWN)
        UntrustedText(
            if (status.isAnswer) stringResource(Res.string.members_last_answer, words) else words,
            style = MaterialTheme.typography.labelMedium,
            color = PoctosTheme.colors.textMuted,
            maxLines = reasonLines,
        )
    }
}

@Composable
private fun MembersSkeleton() {
    Skeleton(stringResource(Res.string.members_loading)) {
        Column {
            repeat(3) { index ->
                Row(
                    Modifier.fillMaxWidth().height(Dimensions.ListRowMinHeight).padding(horizontal = Dimensions.ScreenInset),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SkeletonLine(PoctosTheme.type.mono, Modifier.width(if (index == 0) 160.dp else 130.dp))
                        SkeletonLine(PoctosTheme.type.monoSmall, Modifier.width(200.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            SkeletonBlock(CircleShape, Modifier.size(14.dp.scaledLikeText()))
                            SkeletonLine(MaterialTheme.typography.labelMedium, Modifier.width(60.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun machineTypeText(type: MachineType): String = stringResource(
    when (type) {
        MachineType.INIT, MachineType.CONTROL_PLANE -> Res.string.machine_control_plane
        MachineType.WORKER -> Res.string.machine_worker
        MachineType.UNKNOWN -> Res.string.machine_unknown_type
    },
)

private val SelectedBarWidth = 3.dp

/** Where a table's first cell starts: the screen inset, less the half gap the cell keeps on its own. */
private val CellInset = Dimensions.ScreenInset - 6.dp
private val CellGap = 12.dp

/** A text action's own padding before its label, so the label lines up with the hostnames below. */
private val SortActionInset = 12.dp

/** A row's chevron and the space before it, which the header keeps free so its columns stand over the cells. */
private val ChevronGap = 8.dp
private val ChevronSize = 18.dp
