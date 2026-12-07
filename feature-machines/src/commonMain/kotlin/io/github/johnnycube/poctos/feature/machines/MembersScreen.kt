package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.machine_control_plane
import io.github.johnnycube.poctos.feature.machines.resources.machine_unknown_type
import io.github.johnnycube.poctos.feature.machines.resources.machine_worker
import io.github.johnnycube.poctos.feature.machines.resources.members_empty
import io.github.johnnycube.poctos.feature.machines.resources.members_loading
import io.github.johnnycube.poctos.feature.machines.resources.members_refreshing
import io.github.johnnycube.poctos.feature.machines.resources.members_status_loading
import io.github.johnnycube.poctos.feature.machines.resources.members_title
import io.github.johnnycube.poctos.feature.machines.resources.refresh
import io.github.johnnycube.poctos.ui.activity.ActivityBar
import io.github.johnnycube.poctos.ui.activity.ActivitySpinner
import io.github.johnnycube.poctos.ui.activity.Skeleton
import io.github.johnnycube.poctos.ui.activity.SkeletonBlock
import io.github.johnnycube.poctos.ui.activity.SkeletonLine
import io.github.johnnycube.poctos.ui.activity.StaleContent
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.layout.TitleWithActions
import io.github.johnnycube.poctos.ui.status.StatusBadge
import io.github.johnnycube.poctos.ui.text.NAME_LINES
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

object MembersTags {
    const val LIST = "members-list"
    const val REFRESH = "members-refresh"

    fun member(hostname: String): String = "member-$hostname"
}

/**
 * The machines of a cluster, stateless. A row shows the hostname, its role, its first address and Talos version, and its
 * own status: an answer, a spinner while asked, or that node's failure. Pull down or tap refresh to ask again; with
 * auto refresh on, the screen asks every 30 seconds while it is open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MembersScreen(state: MembersState, onIntent: (MembersIntent) -> Unit, modifier: Modifier = Modifier) {
    var autoRefresh by rememberSaveable { mutableStateOf(false) }
    AutoRefresh(autoRefresh && state.failure == null) { onIntent(MembersIntent.Refresh) }
    Column(modifier.fillMaxSize()) {
        TitleWithActions(
            title = {
                Text(
                    stringResource(Res.string.members_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
            },
            actions = {
                AutoRefreshToggle(autoRefresh, { autoRefresh = it })
                IconAction(
                    PoctosIcons.Refresh,
                    stringResource(Res.string.refresh),
                    { onIntent(MembersIntent.Refresh) },
                    Modifier.testTag(MembersTags.REFRESH),
                )
            },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        ActivityBar(
            active = state.loading || state.refreshing,
            description = stringResource(if (state.loading) Res.string.members_loading else Res.string.members_refreshing),
        )
        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = { onIntent(MembersIntent.Refresh) },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            val failure = state.failure
            when {
                failure != null && state.rows.isEmpty() -> Column(Modifier.fillMaxSize().padding(Dimensions.ScreenInset)) {
                    FailureBlock(failure, onRetry = { onIntent(MembersIntent.Refresh) }, onResolve = { onIntent(MembersIntent.Resolve) })
                }
                state.loading -> MembersSkeleton()
                else -> StaleContent(state.refreshing, stringResource(Res.string.members_refreshing)) {
                    MemberList(state, onIntent)
                }
            }
        }
    }
}

@Composable
private fun MemberList(state: MembersState, onIntent: (MembersIntent) -> Unit) {
    val listState = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().testTag(MembersTags.LIST), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
        state.failure?.let { failure ->
            item(key = "failure") {
                FailureBlock(
                    failure,
                    onRetry = { onIntent(MembersIntent.Refresh) },
                    onResolve = { onIntent(MembersIntent.Resolve) },
                    modifier = Modifier.padding(Dimensions.ScreenInset),
                )
            }
        }
        if (state.rows.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(Res.string.members_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PoctosTheme.colors.textMuted,
                    modifier = Modifier.padding(Dimensions.ScreenInset),
                )
            }
        }
        items(state.rows, key = { it.member.id }) { row ->
            MemberLine(row, selected = row.member.node == state.selectedNode) { onIntent(MembersIntent.Open(row.member)) }
            HorizontalDivider(color = PoctosTheme.colors.line, modifier = Modifier.padding(start = Dimensions.ScreenInset))
        }
    }
}

@Composable
private fun MemberLine(row: MemberRow, selected: Boolean, onClick: () -> Unit) {
    val colors = PoctosTheme.colors
    val member = row.member
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dimensions.ListRowMinHeight)
            .background(if (selected) colors.selected else Color.Transparent)
            // The tint alone is about 1.3:1 against its neighbours; the bar is the mark that does not need colour.
            .drawBehind { if (selected) drawRect(colors.accent, size = Size(SelectedBarWidth.toPx(), size.height)) }
            .semantics { this.selected = selected }
            .focusRing(colors.accent, RectangleShape, outset = 0.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(MembersTags.member(member.hostname))
            .padding(horizontal = Dimensions.ScreenInset, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // The hostname is what tells the rows apart: it wraps whole, and the machine type goes to the next line
            // when the two do not fit side by side.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                UntrustedText(member.hostname, style = PoctosTheme.type.mono, maxLines = NAME_LINES)
                Text(machineTypeText(member.machineType), style = MaterialTheme.typography.labelMedium, color = colors.textMuted)
            }
            UntrustedText(
                listOf(member.node, member.operatingSystem).filter { it.isNotBlank() }.joinToString(" · "),
                style = PoctosTheme.type.monoSmall,
                color = colors.textMuted,
                maxLines = detailLines(),
            )
            StatusCell(row.status)
        }
        Icon(PoctosIcons.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun StatusCell(status: NodeStatus) {
    when (status) {
        NodeStatus.Loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ActivitySpinner(Modifier.size(14.dp.scaledLikeText()), color = PoctosTheme.colors.textMuted)
            Text(
                stringResource(Res.string.members_status_loading),
                style = MaterialTheme.typography.labelMedium,
                color = PoctosTheme.colors.textMuted,
            )
        }
        is NodeStatus.Known -> StatusBadge(status.verdict.state, reason = status.verdict.reason)
        is NodeStatus.Failed -> FailureLine(status.failure, collapsedLines = 2)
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
                            SkeletonBlock(CircleShape, Modifier.size(14.dp))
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
