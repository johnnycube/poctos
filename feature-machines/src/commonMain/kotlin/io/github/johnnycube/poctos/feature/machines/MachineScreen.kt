package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.EtcdDetail
import io.github.johnnycube.poctos.domain.model.LoadAverage
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.MachineDetail
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.MemoryUsage
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.ServiceStatus
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.domain.status.TalosHealth
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.machine_actions
import io.github.johnnycube.poctos.feature.machines.resources.machine_areas
import io.github.johnnycube.poctos.feature.machines.resources.machine_condition_of
import io.github.johnnycube.poctos.feature.machines.resources.machine_control_plane
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd_db
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd_error_of
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd_follower
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd_leader
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd_learner
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd_member_learner
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd_member_self
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd_members
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd_no_leader
import io.github.johnnycube.poctos.feature.machines.resources.machine_etcd_raft
import io.github.johnnycube.poctos.feature.machines.resources.machine_kernel_log
import io.github.johnnycube.poctos.feature.machines.resources.machine_kernel_log_hint
import io.github.johnnycube.poctos.feature.machines.resources.machine_load
import io.github.johnnycube.poctos.feature.machines.resources.machine_load_hint
import io.github.johnnycube.poctos.feature.machines.resources.machine_loading
import io.github.johnnycube.poctos.feature.machines.resources.machine_logs
import io.github.johnnycube.poctos.feature.machines.resources.machine_memory
import io.github.johnnycube.poctos.feature.machines.resources.machine_refreshing
import io.github.johnnycube.poctos.feature.machines.resources.machine_resources
import io.github.johnnycube.poctos.feature.machines.resources.machine_service_message_of
import io.github.johnnycube.poctos.feature.machines.resources.machine_service_open_log
import io.github.johnnycube.poctos.feature.machines.resources.machine_services
import io.github.johnnycube.poctos.feature.machines.resources.machine_services_none
import io.github.johnnycube.poctos.feature.machines.resources.machine_stage_ready
import io.github.johnnycube.poctos.feature.machines.resources.machine_status
import io.github.johnnycube.poctos.feature.machines.resources.machine_unmet
import io.github.johnnycube.poctos.feature.machines.resources.machine_version
import io.github.johnnycube.poctos.feature.machines.resources.machine_version_line
import io.github.johnnycube.poctos.feature.machines.resources.machine_worker
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.ui.activity.ActivityBar
import io.github.johnnycube.poctos.ui.activity.Skeleton
import io.github.johnnycube.poctos.ui.activity.SkeletonLine
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.chips.opensBeside
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.failure.machineName
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.offersKeys
import io.github.johnnycube.poctos.ui.keys.rememberLeaving
import io.github.johnnycube.poctos.ui.keys.screenTitle
import io.github.johnnycube.poctos.ui.layout.ScrollAwayHeader
import io.github.johnnycube.poctos.ui.layout.TitleWithActions
import io.github.johnnycube.poctos.ui.layout.aboveKeyboard
import io.github.johnnycube.poctos.ui.layout.listEndRoom
import io.github.johnnycube.poctos.ui.spoken.AnnouncerHost
import io.github.johnnycube.poctos.ui.spoken.rememberAnnouncer
import io.github.johnnycube.poctos.ui.spoken.spokenAmount
import io.github.johnnycube.poctos.ui.spoken.spokenAs
import io.github.johnnycube.poctos.ui.spoken.spokenLine
import io.github.johnnycube.poctos.ui.status.StatusBadge
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.status.statusWord
import io.github.johnnycube.poctos.ui.text.ExpandableUntrustedText
import io.github.johnnycube.poctos.ui.text.NAME_LINES
import io.github.johnnycube.poctos.ui.text.UntrustedString
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/** Enough for the longest DNS name, 253 characters, at the width of a phone. */
private const val HOSTNAME_LINES = 10

/** In one column, the machine's header and parts keep to a readable width. */
private val ContentMaxWidth = 760.dp

/**
 * From this width of its own the machine reads in two columns, as pock8s's detail does on wide windows. It is the
 * machine's width, not the window's: beside the member list on a 1280 dp tablet the machine has about 740 dp, room for
 * two columns of 360 dp; beside it on a medium window, about 400 dp, one column. The width grows with the font size.
 */
internal val TwoColumnsMinWidth = 640.dp

/** Two columns keep to lines of a readable length each. */
private val TwoColumnsMaxWidth = 1200.dp

object MachineTags {
    const val TITLE = "machine-title"
    const val REFRESH = "machine-refresh"
    const val AUTO_REFRESH = "machine-auto-refresh"
    const val STATUS = "machine-status"
    const val RESOURCES = "machine-resources"
    const val SERVICES = "machine-services"
    const val ETCD = "machine-etcd"
    const val KERNEL_LOG = "machine-kernel-log"
    const val AREAS = "machine-areas"
    const val ACTIONS = "machine-actions"

    /** The failure of a machine of which nothing answered. */
    const val DOWN = "machine-down"

    fun area(area: MachineArea): String = "machine-area-${area.name.lowercase()}"

    fun service(id: String): String = "service-$id"

    /** The row of a service that opens its log. */
    fun serviceLog(id: String): String = "service-log-$id"
}

/**
 * One machine, stateless. Every part answers for itself: a part whose call failed shows that failure in its place and
 * the rest stays. Services are sorted worst first, so an unhealthy one is the first thing seen. etcd appears only on a
 * control plane node. A machine of which every part failed the same way says so once ([wholeFailure]), with the logs and the
 * actions below.
 *
 * With [TwoColumnsMinWidth] of its own, the machine reads in two columns that scroll on their own, as pock8s's detail
 * puts its summary beside its field trees: what the machine is beside what runs on it. Narrower, one column.
 */
@Composable
fun MachineScreen(
    state: MachineState,
    onIntent: (MachineIntent) -> Unit,
    modifier: Modifier = Modifier,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    AutoRefresh(state.polls) { onIntent(MachineIntent.Poll) }
    val asked = remember { AskedRefresh() }
    val announcer = rememberAnnouncer()
    val refresh = {
        asked.ask(state.answers)
        onIntent(MachineIntent.Refresh)
    }
    val down = state.detail?.let { wholeFailure(it) }
    val verdict = (state.failure ?: state.detail?.parts?.failureOfAll())?.let { failedVerdict(it) } ?: Verdict("", null)
    RefreshAnswer(
        asked,
        announcer,
        state.loading || state.refreshing,
        state.answers,
        verdict,
        stringResource(Res.string.machine_refreshing),
    )
    val route = state.route
    // Both columns keep their scroll position; the first is also the one column's ([PartsPlace] has the place over a resize).
    val firstScroll = rememberScrollState()
    val secondScroll = rememberScrollState()
    val fontScale = LocalDensity.current.fontScale
    val leaving = rememberLeaving()
    BoxWithConstraints(modifier.fillMaxSize().offersKeys(mapOf(AppKey.REFRESH to refresh))) {
        // The room grows with the font size, as the member table's: twice the size keeps one column on a medium window.
        // A machine of which nothing answered has nothing to put beside its failure.
        val twoColumns = down == null && machineHasTwoColumns(maxWidth, fontScale)
        val place = rememberPartsPlace(
            columns = if (state.detail == null || down != null) {
                0
            } else if (twoColumns) {
                2
            } else {
                1
            },
            first = firstScroll,
            second = secondScroll,
        )
        val contentWidth = if (twoColumns) TwoColumnsMaxWidth else ContentMaxWidth
        val paneWidth = maxWidth
        ScrollAwayHeader(
            onRefresh = refresh,
            header = {
                // The header keeps to the content's width, so on a wide window the actions end where the content ends.
                Column(Modifier.widthIn(max = contentWidth).fillMaxWidth()) {
                    TitleWithActions(
                        title = {
                            UntrustedText(
                                machineName(route.hostname),
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = HOSTNAME_LINES,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag(MachineTags.TITLE).screenTitle(),
                            )
                        },
                        actions = {
                            val of = UntrustedString.of(machineName(route.hostname)).visibleText
                            AutoRefreshToggle(
                                state.autoRefresh,
                                { onIntent(MachineIntent.AutoRefresh(it)) },
                                of,
                                Modifier.focusPlace(MachineTags.AUTO_REFRESH),
                                paused = state.autoRefreshPaused,
                            )
                            RefreshAction(of, MachineTags.REFRESH, refresh)
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        below = {
                            // On its own line, so the node address is never cut off by the actions beside the hostname.
                            val kind =
                                stringResource(if (route.controlPlane) Res.string.machine_control_plane else Res.string.machine_worker)
                            val line = listOf(kind, route.node).filter { it.isNotBlank() }.joinToString(" · ")
                            UntrustedText(
                                line,
                                spoken = spokenLine(line),
                                style = PoctosTheme.type.monoSmall,
                                color = PoctosTheme.colors.textMuted,
                                maxLines = detailLines(),
                                modifier = Modifier.padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, bottom = 6.dp),
                            )
                        },
                        note = answersAge(state.answeredAt),
                    )
                    if (state.autoRefreshPaused) {
                        AutoRefreshPaused(Modifier.padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, bottom = 6.dp))
                    }
                }
                ActivityBar(
                    active = state.loading || state.refreshing,
                    description = stringResource(if (state.loading) Res.string.machine_loading else Res.string.machine_refreshing),
                    announced = state.loading,
                )
            },
        ) {
            // Beside a log the keyboard that the log's filter opens lies over this pane too.
            Box(Modifier.fillMaxSize().aboveKeyboard()) {
                AnnouncerHost(announcer)
                val failure = state.failure
                val detail = state.detail
                when {
                    // Scrolls: a long failure at a large font size is taller than a phone, and it is shown whole.
                    failure != null && detail == null -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimensions.ScreenInset),
                    ) {
                        FailureBlock(
                            failure,
                            onRetry = refresh,
                            onResolve = { onIntent(MachineIntent.Resolve) },
                        )
                    }
                    detail == null -> MachineSkeleton(twoColumns, Modifier.widthIn(max = contentWidth))
                    else -> {
                        // A failure of the whole refresh leads the first column and scrolls with it, so a long one never
                        // takes the parts' room or is cut; the parts keep their last answers below it.
                        val refreshFailure: @Composable () -> Unit = {
                            failure?.let {
                                FailureBlock(
                                    it,
                                    onRetry = refresh,
                                    onResolve = { onIntent(MachineIntent.Resolve) },
                                    modifier = Modifier.padding(Dimensions.ScreenInset),
                                )
                            }
                        }
                        val parts: @Composable (List<MachinePart>) -> Unit = { parts ->
                            parts.filter {
                                (it != MachinePart.ETCD || detail.etcd != null) && (it != MachinePart.ACTIONS || actions != null)
                            }
                                .forEach { part ->
                                    // By its name, so the sections of a column keep their state when one comes or goes.
                                    key(part) {
                                        PlacedPart(part, place) { MachineSection(part, detail, state, onIntent, leaving, actions) }
                                    }
                                }
                        }
                        if (down != null) {
                            PartsColumn(firstScroll, contentWidth, Modifier.fillMaxWidth()) {
                                FailureBlock(
                                    failure ?: down,
                                    onRetry = refresh,
                                    onResolve = { onIntent(MachineIntent.Resolve) },
                                    modifier = Modifier.padding(Dimensions.ScreenInset).testTag(MachineTags.DOWN),
                                )
                                // No log of a machine that nothing can be asked of.
                                if (down != TalosFailure.UnaskableNode) LogsSection(state.openLog, onIntent, leaving, withServices = false)
                                ActionsSection(actions)
                            }
                        } else if (twoColumns) {
                            Row(Modifier.fillMaxSize()) {
                                PartsColumn(firstScroll, contentWidth / 2, Modifier.width(firstColumnWidth(paneWidth, contentWidth))) {
                                    refreshFailure()
                                    parts(MachinePart.First)
                                }
                                VerticalDivider(color = PoctosTheme.colors.line)
                                PartsColumn(secondScroll, contentWidth / 2, Modifier.weight(1f)) {
                                    parts(MachinePart.Second)
                                }
                            }
                        } else {
                            PartsColumn(firstScroll, contentWidth, Modifier.fillMaxWidth()) {
                                refreshFailure()
                                parts(MachinePart.entries)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Two columns from [TwoColumnsMinWidth] of the machine's own width, grown with the font size, never shrunk by it. */
internal fun machineHasTwoColumns(width: Dp, fontScale: Float): Boolean = width >= TwoColumnsMinWidth * fontScale.coerceAtLeast(1f)

/**
 * The first of two columns that share [content] of a [pane]: half of what the line between them leaves. The second takes the rest
 * of the pane, with the strip beside its lines, so that a swipe there scrolls it.
 */
@Composable
internal fun firstColumnWidth(pane: Dp, content: Dp): Dp = with(LocalDensity.current) {
    ((minOf(pane, content).roundToPx() - DividerDefaults.Thickness.roundToPx()) / 2).toDp()
}

/** [width]: how wide its lines may be. The limit is inside what scrolls, so that a swipe beside them scrolls too. */
@Composable
private fun PartsColumn(scroll: ScrollState, width: Dp, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxHeight()
            .verticalScroll(scroll)
            .wrapContentWidth(Alignment.Start)
            .widthIn(max = width)
            .fillMaxWidth()
            .padding(bottom = listEndRoom(least = 24.dp)),
        content = content,
    )
}

@Composable
private fun MachineSection(
    part: MachinePart,
    detail: MachineDetail,
    state: MachineState,
    onIntent: (MachineIntent) -> Unit,
    leaving: (String) -> Unit,
    actions: (@Composable ColumnScope.() -> Unit)?,
) = when (part) {
    MachinePart.STATUS -> Section(stringResource(Res.string.machine_status), Modifier.testTag(MachineTags.STATUS)) {
        StatusPart(detail.status)
    }
    MachinePart.SERVICES -> Section(stringResource(Res.string.machine_services), Modifier.testTag(MachineTags.SERVICES)) {
        ServicesPart(detail.services, state.openLog, leaving) { onIntent(MachineIntent.OpenLog(LogSource.Service(it))) }
    }
    // Only on a control plane node.
    MachinePart.ETCD -> detail.etcd?.let { etcd ->
        Section(stringResource(Res.string.machine_etcd), Modifier.testTag(MachineTags.ETCD)) { EtcdPart(etcd) }
    } ?: Unit
    MachinePart.RESOURCES -> Section(stringResource(Res.string.machine_resources), Modifier.testTag(MachineTags.RESOURCES)) {
        MemoryPart(detail.memory)
        LoadPart(detail.load)
    }
    MachinePart.VERSION -> Section(stringResource(Res.string.machine_version)) { VersionPart(detail.version) }
    MachinePart.AREAS -> AreasSection(state.openArea, onIntent, leaving)
    MachinePart.LOGS -> LogsSection(state.openLog, onIntent, leaving)
    MachinePart.ACTIONS -> ActionsSection(actions)
}

/**
 * Each opens on its own, as a log does: a node with pods has a link and addresses per pod and a mount per volume, which would make a
 * phone's machine screen endless, and each is asked only when it is looked at.
 */
@Composable
private fun AreasSection(openArea: MachineArea?, onIntent: (MachineIntent) -> Unit, leaving: (String) -> Unit) {
    Section(stringResource(Res.string.machine_areas), Modifier.testTag(MachineTags.AREAS)) {
        MachineArea.entries.forEach { area ->
            LogTarget(
                selected = openArea == area,
                onClick = {
                    leaving(MachineTags.area(area))
                    onIntent(MachineIntent.OpenArea(area))
                },
                modifier = Modifier.focusPlace(MachineTags.area(area)),
            ) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(areaTitle(area), style = MaterialTheme.typography.bodyLarge)
                    Text(areaCommand(area), style = PoctosTheme.type.monoSmall, color = PoctosTheme.colors.textMuted)
                }
            }
        }
    }
}

/** [withServices]: the services are on the screen, whose rows open the other logs. */
@Composable
private fun LogsSection(openLog: LogSource?, onIntent: (MachineIntent) -> Unit, leaving: (String) -> Unit, withServices: Boolean = true) {
    Section(stringResource(Res.string.machine_logs)) {
        LogTarget(
            selected = openLog == LogSource.Kernel,
            onClick = {
                leaving(MachineTags.KERNEL_LOG)
                onIntent(MachineIntent.OpenLog(LogSource.Kernel))
            },
            modifier = Modifier.focusPlace(MachineTags.KERNEL_LOG),
        ) {
            Text(stringResource(Res.string.machine_kernel_log), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        }
        if (withServices) {
            Text(
                stringResource(Res.string.machine_kernel_log_hint),
                style = MaterialTheme.typography.bodySmall,
                color = PoctosTheme.colors.textMuted,
            )
        }
    }
}

/** The writes, when the host passes them (spec, "Before the write"). */
@Composable
private fun ActionsSection(actions: (@Composable ColumnScope.() -> Unit)?) {
    actions?.let { Section(stringResource(Res.string.machine_actions), Modifier.testTag(MachineTags.ACTIONS), content = it) }
}

/**
 * The one failure that stands for a machine of which every part failed, or null. One sentence at each of its seven parts says no
 * more than once, and nothing then said that the machine as a whole does not answer. What broke the connection differs from call
 * to call, a timeout here, a refused connection there, and is the same to the user; any other failure counts as one only with the
 * same words. A part that answered, or failed in its own way, is shown as ever.
 */
@Composable
private fun wholeFailure(detail: MachineDetail): TalosFailure? {
    val failures = detail.allFailures() ?: return null
    val one = failures.all { it.isConnectivity } || failures.map { failureText(it) }.distinct().size == 1
    return detail.status.failureOrNull().takeIf { one }
}

@Composable
private fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        HorizontalDivider(color = PoctosTheme.colors.line)
        Column(Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = PoctosTheme.colors.textMuted,
                modifier = Modifier.semantics { heading() },
            )
            content()
        }
    }
}

/** The part's content on success, its failure in its place otherwise. */
@Composable
private fun <T> Part(outcome: Outcome<T>, content: @Composable (T) -> Unit) {
    when (outcome) {
        is Outcome.Success -> content(outcome.value)
        is Outcome.Failure -> FailureLine(outcome.failure)
    }
}

@Composable
private fun StatusPart(status: Outcome<MachineStatus>) = Part(status) { value ->
    val verdict = TalosHealth.of(value)
    val ready = verdict.state == HealthState.HEALTHY
    // With unmet conditions listed below, the badge says only the state word, so the first condition is not shown twice.
    val reason = when {
        ready -> stringResource(Res.string.machine_stage_ready)
        value.unmetConditions.isNotEmpty() -> null
        else -> verdict.reason
    }
    StatusBadge(verdict.state, reason = reason)
    if (value.unmetConditions.isNotEmpty()) {
        Text(stringResource(Res.string.machine_unmet), style = MaterialTheme.typography.labelMedium, color = PoctosTheme.colors.textMuted)
        value.unmetConditions.forEach { condition ->
            ExpandableUntrustedText(
                "${condition.name}: ${condition.reason}",
                collapsedLines = 3,
                of = stringResource(Res.string.machine_condition_of, spoken(condition.name)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun VersionPart(version: Outcome<TalosVersion>) = Part(version) { value ->
    UntrustedText(value.tag, style = PoctosTheme.type.mono, maxLines = NAME_LINES)
    val build = stringResource(Res.string.machine_version_line, value.arch, value.platform, value.sha.take(SHORT_SHA))
    UntrustedText(
        build,
        spoken = spokenLine(build),
        style = PoctosTheme.type.monoSmall,
        color = PoctosTheme.colors.textMuted,
        maxLines = detailLines(),
    )
}

@Composable
private fun MemoryPart(memory: Outcome<MemoryUsage>) = Part(memory) { value ->
    val used = Format.bytes(value.usedBytes)
    val total = Format.bytes(value.totalBytes)
    val share = Format.percent(value.usedFraction)
    Text(
        stringResource(Res.string.machine_memory, used, total, share),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.spokenAs(stringResource(Res.string.machine_memory, spokenAmount(used), spokenAmount(total), share)),
    )
    UsageBar(value.usedFraction.toFloat())
}

/** A plain bar in ink, as it shows a state and the accent never does: the share is also written out, so the bar is never the only carrier. */
@Composable
private fun UsageBar(fraction: Float) {
    val colors = PoctosTheme.colors
    Box(Modifier.fillMaxWidth().height(6.dp).clip(PoctosShapes.mark).background(colors.line)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(colors.text))
    }
}

@Composable
private fun LoadPart(load: Outcome<LoadAverage>) = Part(load) { value ->
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val averages =
            stringResource(Res.string.machine_load, Format.load(value.load1), Format.load(value.load5), Format.load(value.load15))
        Text(averages, style = PoctosTheme.type.mono, modifier = Modifier.spokenAs(spokenLine(averages)))
        Text(stringResource(Res.string.machine_load_hint), style = MaterialTheme.typography.bodySmall, color = PoctosTheme.colors.textMuted)
    }
}

@Composable
private fun ServicesPart(
    services: Outcome<List<ServiceStatus>>,
    openLog: LogSource?,
    leaving: (String) -> Unit,
    onOpenLog: (String) -> Unit,
) = Part(services) { value ->
    if (value.isEmpty()) {
        Text(
            stringResource(Res.string.machine_services_none),
            style = MaterialTheme.typography.bodyMedium,
            color = PoctosTheme.colors.textMuted,
        )
    }
    TalosHealth.sorted(value).forEach { service ->
        val tag = MachineTags.serviceLog(service.id)
        ServiceLine(service, selected = openLog == LogSource.Service(service.id), Modifier.focusPlace(tag)) {
            leaving(tag)
            onOpenLog(service.id)
        }
    }
}

/** A service and its state; a tap follows its log. The health message stays outside the target, with its own Show all. */
@Composable
private fun ServiceLine(service: ServiceStatus, selected: Boolean, target: Modifier, onOpenLog: () -> Unit) {
    val verdict = TalosHealth.of(service)
    Column(Modifier.fillMaxWidth().testTag(MachineTags.service(service.id)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val label = stringResource(Res.string.machine_service_open_log, UntrustedString.of(service.id).visibleText)
        val word = statusWord(verdict.state)
        LogTarget(selected, onOpenLog, target, label = label) {
            // Talos's own word, as "Running", says what is well; what is not is said as the glyph shows it.
            val said = if (verdict.state == HealthState.HEALTHY) Modifier else Modifier.semantics { contentDescription = word }
            StatusGlyph(verdict.state, said)
            // The state goes below a name that leaves it no room, rather than cut the name.
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                UntrustedText(service.id, style = PoctosTheme.type.mono, maxLines = NAME_LINES)
                UntrustedText(service.state, style = MaterialTheme.typography.labelMedium, color = PoctosTheme.colors.textMuted)
            }
        }
        if (service.healthMessage.isNotBlank() && verdict.state != HealthState.HEALTHY) {
            ExpandableUntrustedText(
                service.healthMessage,
                collapsedLines = 2,
                of = stringResource(Res.string.machine_service_message_of, UntrustedString.of(service.id).visibleText),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 26.dp),
            )
        }
    }
}

/**
 * A row that opens a log or an area, as a member row opens its machine: the whole width of the section, a chevron at
 * the end, and while what it opens is beside the machine, the selected tint with the accent bar, and "Open" for a screen
 * reader. [label] is what a screen reader says the tap does.
 */
@Composable
private fun LogTarget(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = PoctosTheme.colors
    Row(
        modifier
            .bleed(Dimensions.ScreenInset)
            .background(if (selected) colors.selected else Color.Transparent)
            .drawBehind { if (selected) drawRect(colors.accent, size = Size(SelectedBarWidth.toPx(), size.height)) }
            .opensBeside(selected)
            .focusRing(colors.accent, RectangleShape, outset = 0.dp)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .heightIn(min = Dimensions.MinTouchTarget)
            .padding(horizontal = Dimensions.ScreenInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
        Icon(PoctosIcons.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(18.dp.scaledLikeText()))
    }
}

/** Widens a row by [inset] on both sides, past the section's padding, so its tint and its target reach the edges. */
internal fun Modifier.bleed(inset: Dp): Modifier = layout { measurable, constraints ->
    val extra = inset.roundToPx()
    val wide = constraints.copy(
        minWidth = constraints.minWidth + 2 * extra,
        maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + 2 * extra else constraints.maxWidth,
    )
    val placeable = measurable.measure(wide)
    layout(placeable.width - 2 * extra, placeable.height) { placeable.place(-extra, 0) }
}

private val SelectedBarWidth = 3.dp

@Composable
private fun EtcdPart(etcd: EtcdDetail) {
    val self = (etcd.status as? Outcome.Success)?.value?.memberId
    Part(etcd.status) { status ->
        val verdict = TalosHealth.of(status)
        // Alarms are listed below; the badge then says only the state word. etcd's "no leader" error is not one: the
        // line below says it in words.
        StatusBadge(verdict.state, reason = verdict.reason.takeIf { status.otherErrors.isEmpty() })
        Text(
            when {
                status.isLearner -> stringResource(Res.string.machine_etcd_learner)
                status.isLeader -> stringResource(Res.string.machine_etcd_leader)
                status.leaderId == 0UL -> stringResource(Res.string.machine_etcd_no_leader)
                else -> stringResource(Res.string.machine_etcd_follower, Format.memberId(status.leaderId))
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        val size = Format.bytes(status.dbSizeBytes)
        val inUse = Format.bytes(status.dbSizeInUseBytes)
        Text(
            stringResource(Res.string.machine_etcd_db, size, inUse),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.spokenAs(stringResource(Res.string.machine_etcd_db, spokenAmount(size), spokenAmount(inUse))),
        )
        Text(
            stringResource(Res.string.machine_etcd_raft, status.raftIndex.toString(), status.raftTerm.toString()),
            style = PoctosTheme.type.monoSmall,
            color = PoctosTheme.colors.textMuted,
        )
        status.otherErrors.forEachIndexed { index, error ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                StatusGlyph(HealthState.WARNING, Modifier.padding(top = 2.dp))
                ExpandableUntrustedText(
                    error,
                    collapsedLines = 3,
                    of = stringResource(Res.string.machine_etcd_error_of, (index + 1).toString()),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
    Text(
        stringResource(Res.string.machine_etcd_members),
        style = MaterialTheme.typography.labelMedium,
        color = PoctosTheme.colors.textMuted,
        modifier = Modifier.padding(top = 6.dp),
    )
    Part(etcd.members) { members ->
        members.sortedBy { it.hostname }.forEach { member ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                UntrustedText(member.hostname, style = PoctosTheme.type.mono, maxLines = NAME_LINES)
                Text(Format.memberId(member.id), style = PoctosTheme.type.monoSmall, color = PoctosTheme.colors.textMuted)
                if (member.isLearner) {
                    Text(stringResource(Res.string.machine_etcd_member_learner), style = MaterialTheme.typography.labelSmall)
                }
                if (member.id == self) {
                    Text(
                        stringResource(Res.string.machine_etcd_member_self),
                        style = MaterialTheme.typography.labelSmall,
                        color = PoctosTheme.colors.text,
                    )
                }
            }
        }
    }
}

/** Placeholders in the geometry of the parts: one column, or two where the machine will have two. */
@Composable
private fun MachineSkeleton(twoColumns: Boolean, modifier: Modifier) {
    Skeleton(stringResource(Res.string.machine_loading)) {
        Row(modifier.fillMaxWidth()) {
            repeat(if (twoColumns) 2 else 1) {
                Column(Modifier.weight(1f).padding(Dimensions.ScreenInset), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(if (twoColumns) 2 else 4) {
                        SkeletonLine(MaterialTheme.typography.titleSmall, Modifier.fillMaxWidth(0.3f))
                        SkeletonLine(PoctosTheme.type.mono, Modifier.fillMaxWidth(0.7f))
                    }
                }
            }
        }
    }
}

private const val SHORT_SHA = 7
