package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.AddressScope
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.HardwareType
import io.github.johnnycube.poctos.domain.model.LinkState
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkAddress
import io.github.johnnycube.poctos.domain.model.NetworkDetail
import io.github.johnnycube.poctos.domain.model.NetworkLink
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.status.TalosHealth
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.area_addresses
import io.github.johnnycube.poctos.feature.machines.resources.area_addresses_none
import io.github.johnnycube.poctos.feature.machines.resources.area_disk_cdrom
import io.github.johnnycube.poctos.feature.machines.resources.area_disk_read_only
import io.github.johnnycube.poctos.feature.machines.resources.area_disk_rotational
import io.github.johnnycube.poctos.feature.machines.resources.area_disk_serial
import io.github.johnnycube.poctos.feature.machines.resources.area_disks
import io.github.johnnycube.poctos.feature.machines.resources.area_disks_command
import io.github.johnnycube.poctos.feature.machines.resources.area_disks_none
import io.github.johnnycube.poctos.feature.machines.resources.area_link_mtu
import io.github.johnnycube.poctos.feature.machines.resources.area_link_speed
import io.github.johnnycube.poctos.feature.machines.resources.area_links
import io.github.johnnycube.poctos.feature.machines.resources.area_links_none
import io.github.johnnycube.poctos.feature.machines.resources.area_loading
import io.github.johnnycube.poctos.feature.machines.resources.area_machine
import io.github.johnnycube.poctos.feature.machines.resources.area_mount_encrypted
import io.github.johnnycube.poctos.feature.machines.resources.area_mount_read_only
import io.github.johnnycube.poctos.feature.machines.resources.area_mount_volume
import io.github.johnnycube.poctos.feature.machines.resources.area_mounts
import io.github.johnnycube.poctos.feature.machines.resources.area_mounts_command
import io.github.johnnycube.poctos.feature.machines.resources.area_mounts_none
import io.github.johnnycube.poctos.feature.machines.resources.area_network
import io.github.johnnycube.poctos.feature.machines.resources.area_network_command
import io.github.johnnycube.poctos.feature.machines.resources.area_refreshing
import io.github.johnnycube.poctos.feature.machines.resources.hardware_ethernet
import io.github.johnnycube.poctos.feature.machines.resources.hardware_gre
import io.github.johnnycube.poctos.feature.machines.resources.hardware_gre6
import io.github.johnnycube.poctos.feature.machines.resources.hardware_infiniband
import io.github.johnnycube.poctos.feature.machines.resources.hardware_ip6
import io.github.johnnycube.poctos.feature.machines.resources.hardware_ipip
import io.github.johnnycube.poctos.feature.machines.resources.hardware_loopback
import io.github.johnnycube.poctos.feature.machines.resources.hardware_none
import io.github.johnnycube.poctos.feature.machines.resources.hardware_other
import io.github.johnnycube.poctos.feature.machines.resources.hardware_sit
import io.github.johnnycube.poctos.feature.machines.resources.link_down
import io.github.johnnycube.poctos.feature.machines.resources.link_dormant
import io.github.johnnycube.poctos.feature.machines.resources.link_lower_layer_down
import io.github.johnnycube.poctos.feature.machines.resources.link_not_present
import io.github.johnnycube.poctos.feature.machines.resources.link_testing
import io.github.johnnycube.poctos.feature.machines.resources.link_unknown
import io.github.johnnycube.poctos.feature.machines.resources.link_up
import io.github.johnnycube.poctos.feature.machines.resources.refresh
import io.github.johnnycube.poctos.feature.machines.resources.scope_global
import io.github.johnnycube.poctos.feature.machines.resources.scope_host
import io.github.johnnycube.poctos.feature.machines.resources.scope_link
import io.github.johnnycube.poctos.feature.machines.resources.scope_nowhere
import io.github.johnnycube.poctos.feature.machines.resources.scope_site
import io.github.johnnycube.poctos.feature.machines.resources.scope_unknown
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.ui.activity.ActivityBar
import io.github.johnnycube.poctos.ui.activity.Skeleton
import io.github.johnnycube.poctos.ui.activity.SkeletonLine
import io.github.johnnycube.poctos.ui.activity.StaleContent
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.layout.TitleWithActions
import io.github.johnnycube.poctos.ui.status.StatusBadge
import io.github.johnnycube.poctos.ui.text.NAME_LINES
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

object AreaTags {
    const val TITLE = "area-title"
    const val REFRESH = "area-refresh"
    const val LINKS = "area-links"
    const val ADDRESSES = "area-addresses"

    fun disk(id: String): String = "disk-$id"

    fun link(id: String): String = "link-$id"

    fun address(address: String): String = "address-$address"

    fun mount(id: String): String = "mount-$id"
}

/** Every area's content keeps to a readable width, as the machine's one column does. */
private val AreaMaxWidth = 760.dp

/** The network's two parts side by side keep to the machine's two columns. */
private val AreaTwoColumnsMaxWidth = 1200.dp

/**
 * One area of a machine, stateless: its disks, its network or its mounts, as `talosctl get` shows them. The title says
 * the area and the line under it the machine, as a log's does. A call that fails shows its failure in its place; the
 * network's links and addresses fail apart. With the machine's two-column width of its own, the network puts its links
 * beside its addresses.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AreaScreen(state: AreaState, onIntent: (AreaIntent) -> Unit, modifier: Modifier = Modifier) {
    AutoRefresh(state.polls) { onIntent(AreaIntent.Refresh) }
    val route = state.route
    val firstScroll = rememberScrollState()
    val secondScroll = rememberScrollState()
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier.fillMaxSize()) {
        val twoColumns = route.area == MachineArea.NETWORK && machineHasTwoColumns(maxWidth, fontScale)
        val contentWidth = if (twoColumns) AreaTwoColumnsMaxWidth else AreaMaxWidth
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.widthIn(max = contentWidth).fillMaxWidth()) {
                TitleWithActions(
                    title = {
                        Text(
                            areaTitle(route.area),
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.testTag(AreaTags.TITLE).semantics { heading() },
                        )
                    },
                    actions = {
                        AutoRefreshToggle(state.autoRefresh, { onIntent(AreaIntent.AutoRefresh(it)) }, paused = state.autoRefreshPaused)
                        IconAction(
                            PoctosIcons.Refresh,
                            stringResource(Res.string.refresh),
                            { onIntent(AreaIntent.Refresh) },
                            Modifier.testTag(AreaTags.REFRESH),
                        )
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                UntrustedText(
                    stringResource(Res.string.area_machine, route.hostname, route.node),
                    style = PoctosTheme.type.monoSmall,
                    color = PoctosTheme.colors.textMuted,
                    maxLines = detailLines(),
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, bottom = 6.dp),
                )
                if (state.autoRefreshPaused) {
                    AutoRefreshPaused(Modifier.padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, bottom = 6.dp))
                }
            }
            ActivityBar(
                active = state.loading || state.refreshing,
                description = stringResource(if (state.loading) Res.string.area_loading else Res.string.area_refreshing),
            )
            PullToRefreshBox(
                isRefreshing = false,
                onRefresh = { onIntent(AreaIntent.Refresh) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                val content = state.content
                val failure = state.failure
                val failureBlock: @Composable () -> Unit = {
                    failure?.let {
                        FailureBlock(
                            it,
                            onRetry = { onIntent(AreaIntent.Refresh) },
                            onResolve = { onIntent(AreaIntent.Resolve) },
                            modifier = Modifier.padding(Dimensions.ScreenInset),
                        )
                    }
                }
                when {
                    content == null && failure != null -> AreaColumn(firstScroll, Modifier.widthIn(max = contentWidth).fillMaxWidth()) {
                        failureBlock()
                    }
                    content == null -> AreaSkeleton(Modifier.widthIn(max = contentWidth))
                    else -> StaleContent(state.refreshing, stringResource(Res.string.area_refreshing)) {
                        when (content) {
                            is AreaContent.Network -> if (twoColumns) {
                                Row(Modifier.widthIn(max = contentWidth).fillMaxSize()) {
                                    AreaColumn(firstScroll, Modifier.weight(1f)) {
                                        failureBlock()
                                        LinksPart(content.detail)
                                    }
                                    VerticalDivider(color = PoctosTheme.colors.line)
                                    AreaColumn(secondScroll, Modifier.weight(1f)) { AddressesPart(content.detail) }
                                }
                            } else {
                                AreaColumn(firstScroll, Modifier.widthIn(max = contentWidth).fillMaxWidth()) {
                                    failureBlock()
                                    LinksPart(content.detail)
                                    AddressesPart(content.detail)
                                }
                            }
                            is AreaContent.Disks -> AreaColumn(firstScroll, Modifier.widthIn(max = contentWidth).fillMaxWidth()) {
                                AreaPart(content.disks, stringResource(Res.string.area_disks_none), onIntent) { DiskLine(it) }
                            }
                            is AreaContent.Mounts -> AreaColumn(firstScroll, Modifier.widthIn(max = contentWidth).fillMaxWidth()) {
                                AreaPart(content.mounts, stringResource(Res.string.area_mounts_none), onIntent) { MountLine(it) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun areaTitle(area: MachineArea): String = stringResource(
    when (area) {
        MachineArea.DISKS -> Res.string.area_disks
        MachineArea.MOUNTS -> Res.string.area_mounts
        MachineArea.NETWORK -> Res.string.area_network
    },
)

/** The `talosctl` command whose answer the area shows, under its row on the machine screen. */
@Composable
internal fun areaCommand(area: MachineArea): String = stringResource(
    when (area) {
        MachineArea.DISKS -> Res.string.area_disks_command
        MachineArea.MOUNTS -> Res.string.area_mounts_command
        MachineArea.NETWORK -> Res.string.area_network_command
    },
)

@Composable
private fun AreaColumn(scroll: ScrollState, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxHeight().verticalScroll(scroll).padding(bottom = 24.dp), content = content)
}

/**
 * The one list of an area: each item with a line between, what the machine reports when it has none, or the failure
 * of its one call in its place, with the action that can help, as a screen's failure.
 */
@Composable
private fun <T> AreaPart(outcome: Outcome<List<T>>, none: String, onIntent: (AreaIntent) -> Unit, item: @Composable (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Dimensions.ScreenInset, vertical = 14.dp)) {
        when (outcome) {
            is Outcome.Failure -> FailureBlock(
                outcome.failure,
                onRetry = { onIntent(AreaIntent.Refresh) },
                onResolve = { onIntent(AreaIntent.Resolve) },
            )
            is Outcome.Success -> {
                if (outcome.value.isEmpty()) {
                    Text(none, style = MaterialTheme.typography.bodyMedium, color = PoctosTheme.colors.textMuted)
                }
                outcome.value.forEachIndexed { index, value ->
                    if (index > 0) HorizontalDivider(color = PoctosTheme.colors.line, modifier = Modifier.padding(vertical = 10.dp))
                    item(value)
                }
            }
        }
    }
}

/** One item: read as one stop by a screen reader, its name first. */
@Composable
private fun ItemColumn(tag: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().testTag(tag).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(3.dp),
        content = content,
    )
}

/** A name and the words beside it; the words go below a name that leaves them no room. */
@Composable
private fun NameLine(name: String, words: List<String>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        UntrustedText(name, style = PoctosTheme.type.mono, maxLines = NAME_LINES)
        words.forEach { Text(it, style = MaterialTheme.typography.labelMedium, color = PoctosTheme.colors.textMuted) }
    }
}

/**
 * A second line of what the node said, joined with dots; nothing when every part is empty. It wraps, unlike a list
 * row's detail: the details are what an area is opened for, and a speed or an MTU cut off at the end says nothing.
 */
@Composable
private fun DetailLine(parts: List<String>) {
    val text = parts.filter { it.isNotBlank() }.joinToString(" · ")
    if (text.isNotEmpty()) {
        UntrustedText(text, style = PoctosTheme.type.monoSmall, color = PoctosTheme.colors.textMuted, maxLines = DETAIL_LINES)
    }
}

/** Enough for a link's every detail at twice the font size on a 320 dp phone; only a node's nonsense goes past it. */
private const val DETAIL_LINES = 8

@Composable
private fun DiskLine(disk: Disk) = ItemColumn(AreaTags.disk(disk.id)) {
    NameLine(
        disk.devPath.ifBlank { disk.id },
        listOfNotNull(
            stringResource(Res.string.area_disk_read_only).takeIf { disk.readOnly },
            stringResource(Res.string.area_disk_rotational).takeIf { disk.rotational },
            stringResource(Res.string.area_disk_cdrom).takeIf { disk.cdrom },
        ),
    )
    DetailLine(listOf(Format.diskSize(disk.sizeBytes), disk.transport, disk.model))
    if (disk.serial.isNotBlank()) DetailLine(listOf(stringResource(Res.string.area_disk_serial, disk.serial)))
}

@Composable
private fun LinksPart(network: NetworkDetail) {
    Section(stringResource(Res.string.area_links), Modifier.testTag(AreaTags.LINKS)) {
        ItemsOf(network.links, stringResource(Res.string.area_links_none)) { LinkLine(it) }
    }
}

@Composable
private fun AddressesPart(network: NetworkDetail) {
    Section(stringResource(Res.string.area_addresses), Modifier.testTag(AreaTags.ADDRESSES)) {
        ItemsOf(network.addresses, stringResource(Res.string.area_addresses_none)) { AddressLine(it) }
    }
}

/** The items of a part inside a [Section], with a line between them. */
@Composable
private fun <T> ItemsOf(outcome: Outcome<List<T>>, none: String, item: @Composable (T) -> Unit) = Part(outcome) { items ->
    if (items.isEmpty()) Text(none, style = MaterialTheme.typography.bodyMedium, color = PoctosTheme.colors.textMuted)
    items.forEachIndexed { index, value ->
        if (index > 0) HorizontalDivider(color = PoctosTheme.colors.line, modifier = Modifier.padding(vertical = 2.dp))
        item(value)
    }
}

/** A link with its state by glyph and word, never by colour alone, then its kind, hardware address, MTU and speed. */
@Composable
private fun LinkLine(link: NetworkLink) = ItemColumn(AreaTags.link(link.id)) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        UntrustedText(link.id, style = PoctosTheme.type.mono, maxLines = NAME_LINES)
        StatusBadge(TalosHealth.of(link), reason = linkStateWord(link.state))
    }
    val kind = listOf(hardwareWord(link), link.kind).filter { it.isNotBlank() }.joinToString(", ")
    DetailLine(
        listOfNotNull(
            kind,
            link.hardwareAddress,
            stringResource(Res.string.area_link_mtu, link.mtu.toString()),
            link.speedMegabits?.let { stringResource(Res.string.area_link_speed, it.toString()) },
        ),
    )
}

@Composable
private fun AddressLine(address: NetworkAddress) = ItemColumn(AreaTags.address(address.address)) {
    UntrustedText(address.address, style = PoctosTheme.type.mono, maxLines = NAME_LINES)
    DetailLine(listOf(address.linkName, scopeWord(address.scope)))
}

@Composable
private fun MountLine(mount: Mount) = ItemColumn(AreaTags.mount(mount.id)) {
    NameLine(
        mount.target.ifBlank { mount.id },
        listOfNotNull(
            stringResource(Res.string.area_mount_read_only).takeIf { mount.readOnly },
            stringResource(Res.string.area_mount_encrypted).takeIf { mount.encrypted },
        ),
    )
    DetailLine(
        listOf(
            mount.source,
            mount.filesystem,
            mount.volumeId.takeIf { it.isNotBlank() && it != mount.target }
                ?.let { stringResource(Res.string.area_mount_volume, it) }
                .orEmpty(),
        ),
    )
}

@Composable
private fun linkStateWord(state: LinkState): String = stringResource(
    when (state) {
        LinkState.UP -> Res.string.link_up
        LinkState.DOWN -> Res.string.link_down
        LinkState.LOWER_LAYER_DOWN -> Res.string.link_lower_layer_down
        LinkState.DORMANT -> Res.string.link_dormant
        LinkState.TESTING -> Res.string.link_testing
        LinkState.NOT_PRESENT -> Res.string.link_not_present
        LinkState.UNKNOWN -> Res.string.link_unknown
    },
)

@Composable
private fun hardwareWord(link: NetworkLink): String = when (link.hardware) {
    HardwareType.ETHERNET -> stringResource(Res.string.hardware_ethernet)
    HardwareType.LOOPBACK -> stringResource(Res.string.hardware_loopback)
    HardwareType.NONE -> stringResource(Res.string.hardware_none)
    HardwareType.IPIP_TUNNEL -> stringResource(Res.string.hardware_ipip)
    HardwareType.IP6_TUNNEL -> stringResource(Res.string.hardware_ip6)
    HardwareType.SIT_TUNNEL -> stringResource(Res.string.hardware_sit)
    HardwareType.GRE_TUNNEL -> stringResource(Res.string.hardware_gre)
    HardwareType.GRE6_TUNNEL -> stringResource(Res.string.hardware_gre6)
    HardwareType.INFINIBAND -> stringResource(Res.string.hardware_infiniband)
    HardwareType.OTHER -> stringResource(Res.string.hardware_other, link.hardwareType.toString())
}

@Composable
private fun scopeWord(scope: AddressScope): String = stringResource(
    when (scope) {
        AddressScope.GLOBAL -> Res.string.scope_global
        AddressScope.SITE -> Res.string.scope_site
        AddressScope.LINK -> Res.string.scope_link
        AddressScope.HOST -> Res.string.scope_host
        AddressScope.NOWHERE -> Res.string.scope_nowhere
        AddressScope.UNKNOWN -> Res.string.scope_unknown
    },
)

@Composable
private fun AreaSkeleton(modifier: Modifier) {
    Skeleton(stringResource(Res.string.area_loading)) {
        Column(modifier.fillMaxWidth().padding(Dimensions.ScreenInset), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) {
                SkeletonLine(PoctosTheme.type.mono, Modifier.fillMaxWidth(0.4f))
                SkeletonLine(PoctosTheme.type.monoSmall, Modifier.fillMaxWidth(0.8f))
            }
        }
    }
}
