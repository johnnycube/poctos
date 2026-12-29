package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.AddressScope
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.HardwareType
import io.github.johnnycube.poctos.domain.model.LinkState
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkAddress
import io.github.johnnycube.poctos.domain.model.NetworkLink
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.area_addresses
import io.github.johnnycube.poctos.feature.machines.resources.area_addresses_none
import io.github.johnnycube.poctos.feature.machines.resources.area_addresses_none_title
import io.github.johnnycube.poctos.feature.machines.resources.area_disk_cdrom
import io.github.johnnycube.poctos.feature.machines.resources.area_disk_read_only
import io.github.johnnycube.poctos.feature.machines.resources.area_disk_rotational
import io.github.johnnycube.poctos.feature.machines.resources.area_disk_serial
import io.github.johnnycube.poctos.feature.machines.resources.area_disks
import io.github.johnnycube.poctos.feature.machines.resources.area_disks_command
import io.github.johnnycube.poctos.feature.machines.resources.area_disks_none
import io.github.johnnycube.poctos.feature.machines.resources.area_disks_none_title
import io.github.johnnycube.poctos.feature.machines.resources.area_link_mtu
import io.github.johnnycube.poctos.feature.machines.resources.area_link_speed
import io.github.johnnycube.poctos.feature.machines.resources.area_links
import io.github.johnnycube.poctos.feature.machines.resources.area_links_none
import io.github.johnnycube.poctos.feature.machines.resources.area_links_none_title
import io.github.johnnycube.poctos.feature.machines.resources.area_loading
import io.github.johnnycube.poctos.feature.machines.resources.area_machine
import io.github.johnnycube.poctos.feature.machines.resources.area_more_not_shown
import io.github.johnnycube.poctos.feature.machines.resources.area_mount_encrypted
import io.github.johnnycube.poctos.feature.machines.resources.area_mount_read_only
import io.github.johnnycube.poctos.feature.machines.resources.area_mount_volume
import io.github.johnnycube.poctos.feature.machines.resources.area_mounts
import io.github.johnnycube.poctos.feature.machines.resources.area_mounts_command
import io.github.johnnycube.poctos.feature.machines.resources.area_mounts_none
import io.github.johnnycube.poctos.feature.machines.resources.area_mounts_none_title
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
import io.github.johnnycube.poctos.feature.machines.resources.link_dormant
import io.github.johnnycube.poctos.feature.machines.resources.link_down
import io.github.johnnycube.poctos.feature.machines.resources.link_lower_layer_down
import io.github.johnnycube.poctos.feature.machines.resources.link_not_present
import io.github.johnnycube.poctos.feature.machines.resources.link_testing
import io.github.johnnycube.poctos.feature.machines.resources.link_unknown
import io.github.johnnycube.poctos.feature.machines.resources.link_up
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
import io.github.johnnycube.poctos.ui.empty.EmptyState
import io.github.johnnycube.poctos.ui.failure.machineName
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.offersKeys
import io.github.johnnycube.poctos.ui.keys.readByKeys
import io.github.johnnycube.poctos.ui.keys.screenTitle
import io.github.johnnycube.poctos.ui.layout.ScrollAwayHeader
import io.github.johnnycube.poctos.ui.layout.TitleWithActions
import io.github.johnnycube.poctos.ui.layout.listEndRoom
import io.github.johnnycube.poctos.ui.spoken.AnnouncerHost
import io.github.johnnycube.poctos.ui.spoken.rememberAnnouncer
import io.github.johnnycube.poctos.ui.spoken.spokenAmount
import io.github.johnnycube.poctos.ui.spoken.spokenLine
import io.github.johnnycube.poctos.ui.status.StatusBadge
import io.github.johnnycube.poctos.ui.text.NAME_LINES
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

object AreaTags {
    const val TITLE = "area-title"
    const val REFRESH = "area-refresh"
    const val AUTO_REFRESH = "area-auto-refresh"
    const val LINKS = "area-links"
    const val ADDRESSES = "area-addresses"

    /** The area's list; with two columns, the left one. */
    const val LIST = "area-list"
    const val ADDRESSES_LIST = "area-addresses-list"

    fun disk(id: String): String = "disk-$id"

    fun link(id: String): String = "link-$id"

    fun address(address: String): String = "address-$address"

    fun mount(id: String): String = "mount-$id"

    /** The empty state of a part the machine lists none of: `disk`, `mount`, `link` or `address`. */
    fun none(part: String): String = "area-none-$part"

    /** "N more not shown" under a list longer than [AREA_ITEMS_SHOWN]. */
    fun more(part: String): String = "area-more-$part"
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
@Composable
fun AreaScreen(state: AreaState, onIntent: (AreaIntent) -> Unit, modifier: Modifier = Modifier) {
    AutoRefresh(state.polls) { onIntent(AreaIntent.Poll) }
    val asked = remember { AskedRefresh() }
    val announcer = rememberAnnouncer()
    val refresh = {
        asked.ask(state.answers)
        onIntent(AreaIntent.Refresh)
    }
    val verdict = (state.failure ?: state.content?.parts?.failureOfAll())?.let { failedVerdict(it) } ?: Verdict("", null)
    RefreshAnswer(asked, announcer, state.loading || state.refreshing, state.answers, verdict, stringResource(Res.string.area_refreshing))
    val route = state.route
    val firstList = rememberLazyListState()
    val secondList = rememberLazyListState()
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier.fillMaxSize().offersKeys(mapOf(AppKey.REFRESH to refresh))) {
        val twoColumns = route.area == MachineArea.NETWORK && machineHasTwoColumns(maxWidth, fontScale)
        val contentWidth = if (twoColumns) AreaTwoColumnsMaxWidth else AreaMaxWidth
        val paneWidth = maxWidth
        // A part of the list, so that a swipe beside its lines scrolls it too.
        val beside = (maxWidth - contentWidth).coerceAtLeast(0.dp)
        ScrollAwayHeader(
            onRefresh = refresh,
            header = {
                Column(Modifier.widthIn(max = contentWidth).fillMaxWidth()) {
                    TitleWithActions(
                        title = {
                            Text(
                                areaTitle(route.area),
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.testTag(AreaTags.TITLE).screenTitle(),
                            )
                        },
                        actions = {
                            val of = areaTitle(route.area)
                            AutoRefreshToggle(
                                state.autoRefresh,
                                { onIntent(AreaIntent.AutoRefresh(it)) },
                                of,
                                Modifier.focusPlace(AreaTags.AUTO_REFRESH),
                                paused = state.autoRefreshPaused,
                            )
                            RefreshAction(of, AreaTags.REFRESH, refresh)
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        below = {
                            val machine = stringResource(Res.string.area_machine, machineName(route.hostname), route.node)
                            UntrustedText(
                                machine,
                                spoken = spokenLine(machine),
                                style = PoctosTheme.type.monoSmall,
                                color = PoctosTheme.colors.textMuted,
                                maxLines = detailLines(),
                                overflow = TextOverflow.Ellipsis,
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
                    description = stringResource(if (state.loading) Res.string.area_loading else Res.string.area_refreshing),
                    announced = state.loading,
                )
            },
        ) {
            Box(Modifier.fillMaxSize()) {
                AnnouncerHost(announcer)
                val content = state.content
                val failure = state.failure
                val actions = PartActions(refresh, { onIntent(AreaIntent.Resolve) })
                when {
                    content == null && failure != null -> AreaList(firstList, Modifier.fillMaxWidth(), beside) {
                        failureItem(failure, actions)
                    }
                    content == null -> AreaSkeleton(Modifier.widthIn(max = contentWidth))
                    else -> {
                        when (content) {
                            is AreaContent.Network -> if (twoColumns) {
                                Row(Modifier.fillMaxSize()) {
                                    AreaList(firstList, Modifier.width(firstColumnWidth(paneWidth, contentWidth))) {
                                        failure?.let { failureItem(it, actions) }
                                        links(content.links, actions)
                                    }
                                    VerticalDivider(color = PoctosTheme.colors.line)
                                    AreaList(secondList, Modifier.weight(1f), beside, tag = AreaTags.ADDRESSES_LIST) {
                                        addresses(content.addresses, actions)
                                    }
                                }
                            } else {
                                AreaList(firstList, Modifier.fillMaxWidth(), beside) {
                                    failure?.let { failureItem(it, actions) }
                                    links(content.links, actions)
                                    addresses(content.addresses, actions)
                                }
                            }
                            is AreaContent.Disks -> AreaList(firstList, Modifier.fillMaxWidth(), beside) {
                                val none = Res.string.area_disks_none_title to Res.string.area_disks_none
                                areaItems("disk", content.disks, none, actions, ItemSpacing) { DiskLine(it) }
                            }
                            is AreaContent.Mounts -> AreaList(firstList, Modifier.fillMaxWidth(), beside) {
                                val none = Res.string.area_mounts_none_title to Res.string.area_mounts_none
                                areaItems("mount", content.mounts, none, actions, ItemSpacing) { MountLine(it) }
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

/** What a failed part offers: ask again, or the permission it needs. */
private class PartActions(val retry: () -> Unit, val resolve: () -> Unit)

/** The space around the line between two disks or mounts; a section's items sit closer. */
private val ItemSpacing = 10.dp
private val SectionItemSpacing = 2.dp

/**
 * An area's items, lazy: only the rows on screen are composed, so the first [AREA_ITEMS_SHOWN] of a node with
 * thousands of links scroll as smoothly as a few. [beside] stays empty after its lines.
 */
@Composable
private fun AreaList(
    state: LazyListState,
    modifier: Modifier,
    beside: Dp = 0.dp,
    tag: String = AreaTags.LIST,
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        // Nothing in it to press but a Retry, so the keyboard scrolls the list itself.
        modifier.fillMaxHeight().testTag(tag).readByKeys(state),
        state = state,
        contentPadding = PaddingValues(top = 4.dp, end = beside, bottom = listEndRoom(least = 24.dp)),
        content = content,
    )
}

/** The failure of a call in its place, with the action that can help, as a screen's failure. */
private fun LazyListScope.failureItem(failure: TalosFailure, actions: PartActions, key: String = "failure") {
    item(key = key) {
        FailureBlock(
            failure,
            onRetry = actions.retry,
            onResolve = actions.resolve,
            modifier = Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 10.dp),
        )
    }
}

/**
 * The items of one list of an area, each under a stable key with a line between them: what the machine reports when
 * it has none, the failure of its call in its place, and how many more the node listed past [AREA_ITEMS_SHOWN].
 */
private fun <T> LazyListScope.areaItems(
    part: String,
    outcome: Outcome<Shown<T>>,
    /** The title and the sentence of the empty state when the machine lists none. */
    none: Pair<StringResource, StringResource>,
    actions: PartActions,
    spacing: Dp,
    item: @Composable (T) -> Unit,
) {
    when (outcome) {
        is Outcome.Failure -> failureItem(outcome.failure, actions, key = "$part-failure")
        is Outcome.Success -> {
            val shown = outcome.value
            if (shown.items.isEmpty()) {
                item(key = "$part-none") {
                    Box(Modifier.fillParentMaxWidth().testTag(AreaTags.none(part)), contentAlignment = Alignment.TopCenter) {
                        EmptyState(PoctosIcons.Node, stringResource(none.first), stringResource(none.second))
                    }
                }
            }
            itemsIndexed(shown.items, key = { index, _ -> "$part:${shown.keys[index]}" }) { index, value ->
                Column(Modifier.padding(horizontal = Dimensions.ScreenInset).padding(top = if (index == 0) 10.dp else 0.dp)) {
                    if (index > 0) HorizontalDivider(color = PoctosTheme.colors.line, modifier = Modifier.padding(vertical = spacing))
                    item(value)
                }
            }
            if (shown.notShown > 0) {
                item(key = "$part-more") {
                    Text(
                        stringResource(Res.string.area_more_not_shown, shown.notShown.toString()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PoctosTheme.colors.textMuted,
                        modifier = Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 12.dp).testTag(AreaTags.more(part)),
                    )
                }
            }
        }
    }
}

/** A section's heading as an item of its own, with the line above it that a [Section] draws. */
private fun LazyListScope.sectionHeading(key: String, title: StringResource, tag: String) {
    item(key = key) {
        Column(Modifier.fillMaxWidth().testTag(tag)) {
            HorizontalDivider(color = PoctosTheme.colors.line)
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleSmall,
                color = PoctosTheme.colors.textMuted,
                modifier = Modifier.padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, top = 14.dp)
                    .semantics { heading() },
            )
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
 * Each part is cut on its own first, so a long model or kind from the node cannot push the MTU, the speed or the
 * serial out of the lines it has. A screen reader gets every part whole, sizes and speeds with their units in words.
 */
@Composable
private fun DetailLine(parts: List<String>) {
    val shown = parts.filter { it.isNotBlank() }
    if (shown.isNotEmpty()) {
        UntrustedText(
            shown.joinToString(" · ") { capped(it) },
            style = PoctosTheme.type.monoSmall,
            color = PoctosTheme.colors.textMuted,
            maxLines = DETAIL_LINES,
            spoken = shown.map { spokenAmount(it) }.joinToString(", "),
        )
    }
}

/** Enough for a link's every detail at twice the font size on a 320 dp phone; only a node's nonsense goes past it. */
private const val DETAIL_LINES = 8

/** Longer than any model, kind or source Talos reports; past it a part ends in an ellipsis. */
internal const val DETAIL_PART_CHARS = 64

internal fun capped(part: String): String = if (part.length <= DETAIL_PART_CHARS) part else part.take(DETAIL_PART_CHARS - 1) + "…"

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

private fun LazyListScope.links(links: Outcome<Shown<LinkRow>>, actions: PartActions) {
    sectionHeading("links-heading", Res.string.area_links, AreaTags.LINKS)
    areaItems("link", links, Res.string.area_links_none_title to Res.string.area_links_none, actions, SectionItemSpacing) { LinkLine(it) }
}

private fun LazyListScope.addresses(addresses: Outcome<Shown<NetworkAddress>>, actions: PartActions) {
    sectionHeading("addresses-heading", Res.string.area_addresses, AreaTags.ADDRESSES)
    val none = Res.string.area_addresses_none_title to Res.string.area_addresses_none
    areaItems("address", addresses, none, actions, SectionItemSpacing) { AddressLine(it) }
}

/** A link with its state by glyph and word, never by colour alone, then its kind, hardware address, MTU and speed. */
@Composable
private fun LinkLine(row: LinkRow) = ItemColumn(AreaTags.link(row.link.id)) {
    val link = row.link
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        UntrustedText(link.id, style = PoctosTheme.type.mono, maxLines = NAME_LINES)
        StatusBadge(row.state, reason = linkStateWord(link.state))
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
