package io.github.johnnycube.poctos.feature.shell.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.CertificateKind
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.shell.ClusterRow
import io.github.johnnycube.poctos.feature.shell.ShellIntent
import io.github.johnnycube.poctos.feature.shell.ShellState
import io.github.johnnycube.poctos.feature.shell.resources.Res
import io.github.johnnycube.poctos.feature.shell.resources.demo_failed
import io.github.johnnycube.poctos.feature.shell.resources.demo_remove_body
import io.github.johnnycube.poctos.feature.shell.resources.demo_try
import io.github.johnnycube.poctos.feature.shell.resources.home_about
import io.github.johnnycube.poctos.feature.shell.resources.home_add_cluster
import io.github.johnnycube.poctos.feature.shell.resources.home_ca_expired
import io.github.johnnycube.poctos.feature.shell.resources.home_ca_expires
import io.github.johnnycube.poctos.feature.shell.resources.home_certificate_expired
import io.github.johnnycube.poctos.feature.shell.resources.home_certificate_expires
import io.github.johnnycube.poctos.feature.shell.resources.home_certificate_valid
import io.github.johnnycube.poctos.feature.shell.resources.home_empty_body
import io.github.johnnycube.poctos.feature.shell.resources.home_empty_title
import io.github.johnnycube.poctos.feature.shell.resources.home_list_lost
import io.github.johnnycube.poctos.feature.shell.resources.home_list_lost_ok
import io.github.johnnycube.poctos.feature.shell.resources.home_manage
import io.github.johnnycube.poctos.feature.shell.resources.home_manage_done
import io.github.johnnycube.poctos.feature.shell.resources.home_managing
import io.github.johnnycube.poctos.feature.shell.resources.home_managing_ended
import io.github.johnnycube.poctos.feature.shell.resources.home_remove
import io.github.johnnycube.poctos.feature.shell.resources.home_remove_body
import io.github.johnnycube.poctos.feature.shell.resources.home_remove_cancel
import io.github.johnnycube.poctos.feature.shell.resources.home_remove_cluster
import io.github.johnnycube.poctos.feature.shell.resources.home_remove_title
import io.github.johnnycube.poctos.feature.shell.resources.home_settings
import io.github.johnnycube.poctos.feature.shell.resources.home_title
import io.github.johnnycube.poctos.ui.chips.DestructiveButton
import io.github.johnnycube.poctos.ui.chips.PrimaryButton
import io.github.johnnycube.poctos.ui.chips.RowAction
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.WayOutAndAct
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.context.ContextTags
import io.github.johnnycube.poctos.ui.context.DemoMark
import io.github.johnnycube.poctos.ui.context.RoleMarker
import io.github.johnnycube.poctos.ui.context.roleAdviceText
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.PlacesInList
import io.github.johnnycube.poctos.ui.keys.focusAfter
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.rememberLeaving
import io.github.johnnycube.poctos.ui.keys.requestFocusIfThere
import io.github.johnnycube.poctos.ui.keys.screenTitle
import io.github.johnnycube.poctos.ui.layout.ActionBesideOrBelow
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalShortWindow
import io.github.johnnycube.poctos.ui.layout.TitleWithActions
import io.github.johnnycube.poctos.ui.layout.listEndRoom
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.text.NAME_LINES
import io.github.johnnycube.poctos.ui.text.UntrustedString
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

object HomeTags {
    const val LIST = "home-list"
    const val IMPORT = "home-import"
    const val DEMO = "home-demo"
    const val DEMO_FAILED = "home-demo-failed"
    const val MANAGE = "home-manage"
    const val ANNOUNCEMENT = "home-announcement"
    const val CONFIRM_REMOVAL = "home-confirm-removal"
    const val SETTINGS = "home-settings"
    const val ABOUT = "home-about"
    const val LIST_LOST = "home-list-lost"
    const val LIST_LOST_OK = "home-list-lost-ok"

    fun cluster(name: String): String = "home-cluster-$name"

    fun remove(name: String): String = "home-remove-$name"
}

/**
 * Home: the imported clusters, one tap from their machines. Each row says what its identity may do in words and with
 * the role marker, where it is reached, and how long its certificate lasts. Wider windows show the endpoints on the
 * same line instead of making rows bigger.
 *
 * Removing is out of the way, as in pock8s: Manage in the title turns Home into its Manage mode ([managing]), where
 * each row shows Remove instead of opening its cluster, and Done turns it back. The
 * list keeps its scroll position across the switch, because it stays the same list. [asking] is the cluster whose [RemovalQuestion] is open.
 *
 * A cluster is added from the dock, where the thumb is, or from the rail. Only a Home without clusters has a button of its
 * own for it, unless the window is short, and the dock and the rail then have none ([ShellState.offersAdd]). Under it stands the
 * quiet way to the demo cluster, which Add cluster has too.
 */
@Composable
fun HomeScreen(
    clusters: List<ClusterRow>,
    ready: Boolean,
    onIntent: (ShellIntent) -> Unit,
    modifier: Modifier = Modifier,
    managing: Boolean = false,
    removeFocus: RemoveFocus = remember { RemoveFocus() },
    asking: ClusterId? = null,
    listLost: Boolean = false,
    offersDemo: Boolean = false,
    demoFailed: Boolean = false,
) {
    val listState = rememberLazyListState()
    val manageFocus = remember { FocusRequester() }
    val importFocus = remember { FocusRequester() }
    val switch = remember { ManageSwitch() }
    val leaving = rememberLeaving()
    FocusAfterRemove(managing, clusters, removeFocus, listState, manageFocus, importFocus)
    // Home can leave while a Remove has the focus; what it knew of that focus leaves with it.
    DisposableEffect(removeFocus) {
        onDispose {
            removeFocus.onRemove = false
            removeFocus.askedFor = null
        }
    }
    Box(modifier.fillMaxSize()) {
        if (ready && clusters.isEmpty()) {
            EmptyHome(onIntent, importFocus, leaving, listLost, offersDemo, demoFailed)
        } else {
            ClusterList(clusters, managing, onIntent, listState, manageFocus, switch, removeFocus, leaving, asking, listLost)
        }
        ModeAnnouncement(managing, switch)
    }
}

/**
 * Where the keyboard focus was among the controls of Manage: on a Remove ([onRemove]), or in the question that a
 * Remove opened when it was answered with Remove, for the cluster [askedFor]. Plain fields, not state: nothing is drawn from them, they are only read
 * when a Remove goes away. The shell shares one between Home and its [RemovalQuestion].
 */
class RemoveFocus {
    internal var onRemove = false
    internal var askedFor: ClusterId? = null
}

/** The mode that a tap on Manage or Done has asked for, until the mode is switched. */
private class ManageSwitch {
    var asked: Boolean? = null
}

/**
 * With a keyboard, a Remove that has the focus can go away under it: the mode ends (Esc, Back) or its cluster is
 * removed, also through the question it opened. The focus would then fall to nothing, so it goes to Manage, or to the
 * import when no cluster is left. Only then: when the focus is elsewhere, on the rail for one, it stays there. Only in
 * keyboard mode: a touch user gets no focus ring out of nowhere. Bringing Manage into view scrolls the list to the top,
 * as moving the focus there by hand would.
 */
@Composable
private fun FocusAfterRemove(
    managing: Boolean,
    clusters: List<ClusterRow>,
    removeFocus: RemoveFocus,
    listState: LazyListState,
    manageFocus: FocusRequester,
    importFocus: FocusRequester,
) {
    val inputModes = LocalInputModeManager.current
    val count = clusters.size
    val seen = remember { mutableStateOf(managing to count) }
    // Read while composing the change, before a Remove that leaves takes its focus with it.
    val onRemove = removeFocus.onRemove
    val answered = removeFocus.askedFor?.let { id -> clusters.none { it.badge.id == id } } == true
    LaunchedEffect(managing, count) {
        val (wasManaging, before) = seen.value
        seen.value = managing to count
        val removeWentAway = wasManaging && (!managing || count < before)
        if (!removeWentAway) return@LaunchedEffect
        val hadFocus = onRemove || (answered && count < before)
        removeFocus.onRemove = false
        removeFocus.askedFor = null
        if (!hadFocus || inputModes.inputMode != InputMode.Keyboard) return@LaunchedEffect
        if (count == 0) {
            importFocus.requestFocusIfThere()
        } else {
            if (listState.layoutInfo.visibleItemsInfo.none { it.key == TITLE_KEY }) {
                listState.scrollToItem(0)
                withFrameNanos {}
            }
            manageFocus.requestFocusIfThere()
        }
    }
}

/**
 * Says a switch that Manage or Done did not make, such as Back, Esc or the last removal: one polite live region outside
 * the list, so it speaks even when the title with Manage has scrolled out of the composition. Only on a change, never
 * on first show or after a recreation. A tap on the action is not said here: the focused action says its new label
 * and state description itself, and a second voice would repeat it. The text goes again after [ANNOUNCED_FOR_MILLIS],
 * silently, so the region leaves no invisible stop for a screen reader's swipe.
 */
@Composable
private fun ModeAnnouncement(managing: Boolean, switch: ManageSwitch) {
    val on = stringResource(Res.string.home_managing)
    val off = stringResource(Res.string.home_managing_ended)
    val seen = remember { mutableStateOf(managing) }
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(managing) {
        if (seen.value == managing) return@LaunchedEffect
        seen.value = managing
        val byTheAction = switch.asked == managing
        switch.asked = null
        if (byTheAction) {
            said = null
            return@LaunchedEffect
        }
        said = if (managing) on else off
        delay(ANNOUNCED_FOR_MILLIS)
        said = null
    }
    Box(
        Modifier.size(1.dp).testTag(HomeTags.ANNOUNCEMENT).semantics {
            liveRegion = LiveRegionMode.Polite
            said?.let { contentDescription = it }
        },
    )
}

@Composable
private fun ClusterList(
    clusters: List<ClusterRow>,
    managing: Boolean,
    onIntent: (ShellIntent) -> Unit,
    listState: LazyListState,
    manageFocus: FocusRequester,
    switch: ManageSwitch,
    removeFocus: RemoveFocus,
    leaving: (String) -> Unit,
    asking: ClusterId?,
    listLost: Boolean,
) {
    val wide = LocalLayoutClass.current != LayoutClass.COMPACT
    PlacesInList(listState) { key ->
        // The title is the first item.
        if (key == HomeTags.SETTINGS || key == HomeTags.ABOUT) return@PlacesInList clusters.size + 1
        clusters.indexOfFirst { it.badge.id.value == key || removeKey(it) == key }.takeIf { it >= 0 }?.plus(1)
    }
    LazyColumn(
        Modifier.fillMaxSize().testTag(HomeTags.LIST),
        state = listState,
        contentPadding = PaddingValues(bottom = listEndRoom(least = 16.dp)),
    ) {
        item(key = TITLE_KEY) {
            TitleWithActions(
                title = {
                    Text(
                        stringResource(Res.string.home_title),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.screenTitle(),
                    )
                },
                actions = { ManageAction(managing, onIntent, manageFocus, switch) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                actionsEndInset = 12.dp,
            )
        }
        if (listLost) {
            item(key = LOST_KEY) { ListLost(onIntent, Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 8.dp)) }
        }
        items(clusters, key = { it.badge.id.value }) { row ->
            ClusterLine(row, wide, managing, onIntent, removeFocus, leaving, asking == row.badge.id)
            HorizontalDivider(color = PoctosTheme.colors.line, modifier = Modifier.padding(start = Dimensions.ScreenInset))
        }
        item(key = ABOUT_KEY) { AppActions(onIntent, leaving, Modifier.padding(start = 8.dp, top = 8.dp)) }
    }
}

/**
 * The cluster list could not be kept: its database key was gone. Said here once, until OK, also after a restart. The clusters
 * would otherwise just be missing.
 */
@Composable
private fun ListLost(onIntent: (ShellIntent) -> Unit, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    Surface(
        modifier.fillMaxWidth().testTag(HomeTags.LIST_LOST),
        shape = MaterialTheme.shapes.small,
        color = colors.raised,
        contentColor = colors.text,
        border = BorderStroke(1.dp, colors.status(HealthState.WARNING)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusGlyph(HealthState.WARNING, size = 18.dp.scaledLikeText())
                Text(stringResource(Res.string.home_list_lost), style = MaterialTheme.typography.bodyMedium)
            }
            RowAction(
                onClick = { onIntent(ShellIntent.AcknowledgeListLoss) },
                modifier = Modifier.align(Alignment.End).testTag(HomeTags.LIST_LOST_OK),
            ) { Text(stringResource(Res.string.home_list_lost_ok)) }
        }
    }
}

/** A way in for people without a cluster at hand. Quiet, so Add cluster stays the thing to do here. */
@Composable
private fun TryDemo(onIntent: (ShellIntent) -> Unit, leaving: (String) -> Unit, failed: Boolean, modifier: Modifier = Modifier) {
    Column(modifier) {
        TextAction(
            stringResource(Res.string.demo_try),
            onClick = {
                leaving(HomeTags.DEMO)
                onIntent(ShellIntent.TryDemo)
            },
            modifier = Modifier.focusPlace(HomeTags.DEMO),
        )
        if (failed) {
            Text(
                stringResource(Res.string.demo_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = PoctosTheme.colors.status(HealthState.FAILED),
                modifier = Modifier.testTag(HomeTags.DEMO_FAILED).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/**
 * The ways to the app's settings and to About, at the foot of Home: out of the way of the clusters, always there, also with
 * none imported. [about] is on About alone. One goes below the other where they do not fit side by side.
 */
@Composable
private fun AppActions(
    onIntent: (ShellIntent) -> Unit,
    leaving: (String) -> Unit,
    modifier: Modifier = Modifier,
    about: Modifier = Modifier,
) {
    FlowRow(modifier) {
        TextAction(
            stringResource(Res.string.home_settings),
            onClick = {
                leaving(HomeTags.SETTINGS)
                onIntent(ShellIntent.OpenSettings)
            },
            modifier = Modifier.focusPlace(HomeTags.SETTINGS),
        )
        TextAction(
            stringResource(Res.string.home_about),
            onClick = {
                leaving(HomeTags.ABOUT)
                onIntent(ShellIntent.OpenAbout)
            },
            modifier = about.focusPlace(HomeTags.ABOUT),
        )
    }
}

/**
 * Manage, or Done while managing, always as wide as the wider of the two, so a second tap lands where the first did. While managing, the mode is its state description; [ModeAnnouncement] says the
 * switch.
 */
@Composable
private fun ManageAction(managing: Boolean, onIntent: (ShellIntent) -> Unit, focus: FocusRequester, switch: ManageSwitch) {
    val state = stringResource(Res.string.home_managing)
    val manage = stringResource(Res.string.home_manage)
    val done = stringResource(Res.string.home_manage_done)
    TextAction(
        if (managing) done else manage,
        onClick = {
            switch.asked = !managing
            onIntent(if (managing) ShellIntent.StopManaging else ShellIntent.StartManaging)
        },
        modifier = Modifier.focusPlace(HomeTags.MANAGE).focusRequester(focus).semantics {
            if (managing) stateDescription = state
        },
        reserve = listOf(manage, done),
    )
}

@Composable
private fun ClusterLine(
    row: ClusterRow,
    wide: Boolean,
    managing: Boolean,
    onIntent: (ShellIntent) -> Unit,
    removeFocus: RemoveFocus,
    leaving: (String) -> Unit,
    asking: Boolean,
) {
    val colors = PoctosTheme.colors
    val badge = row.badge
    // A row opens its cluster; while managing it is text with Remove beside it, read as one before its Remove.
    val target = if (managing) {
        Modifier.testTag(HomeTags.cluster(badge.name)).semantics(mergeDescendants = true) {}
    } else {
        Modifier
            .focusPlace(HomeTags.cluster(badge.name), key = badge.id.value)
            .focusRing(colors.accent, RectangleShape, outset = 0.dp)
            .clickable(role = Role.Button) {
                leaving(badge.id.value)
                onIntent(ShellIntent.OpenCluster(badge.id))
            }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dimensions.ListRowMinHeight)
            .then(target)
            // Remove brings its own margin inside its touch target; text alone keeps the screen inset.
            .padding(start = Dimensions.ScreenInset, end = if (managing) 4.dp else Dimensions.ScreenInset, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(PoctosIcons.Cluster, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(20.dp.scaledLikeText()))
        val remove = @Composable {
            // An action inside a row: an outlined slab, never an underline, so it is told from the row by its form. A
            // screen reader hears which cluster it removes; the name is shown with its escapes, as on screen.
            val description = stringResource(Res.string.home_remove_cluster, UntrustedString.of(badge.name).visibleText)
            RowAction(
                onClick = { onIntent(ShellIntent.RequestRemoval(badge.id)) },
                label = colors.textMuted,
                modifier = Modifier
                    .focusPlace(HomeTags.remove(badge.name), key = removeKey(row))
                    .semantics { contentDescription = description }
                    .onFocusChanged { removeFocus.onRemove = it.hasFocus }
                    .focusAfter(asking),
            ) { Text(stringResource(Res.string.home_remove), Modifier.clearAndSetSemantics {}) }
        }
        when {
            wide -> {
                ClusterText(row, wide = true, Modifier.weight(1f))
                Endpoints(row.endpoints, Modifier.weight(0.8f))
                if (managing) remove()
            }
            // At a large font size on a phone, Remove moves below the text instead of squeezing it to a few letters.
            managing -> ActionBesideOrBelow(action = remove, modifier = Modifier.weight(1f)) { ClusterText(row, wide = false) }
            else -> ClusterText(row, wide = false, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ClusterText(row: ClusterRow, wide: Boolean, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    val badge = row.badge
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            UntrustedText(badge.name, style = MaterialTheme.typography.titleMedium, maxLines = NAME_LINES)
            if (badge.demo) DemoMark()
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoleMarker(badge.advice)
            Text(
                roleAdviceText(badge.advice),
                style = MaterialTheme.typography.bodySmall,
                color = if (badge.advice == RoleAdvice.READ_ONLY) colors.textMuted else colors.text,
            )
        }
        if (!wide) Endpoints(row.endpoints)
        CertificateLine(row)
    }
}

/**
 * The endpoints, each a text of its own that wraps to the next line as a whole: a long one is cut in its middle, never
 * at its end, so the port Home adds to an endpoint written as a URL stays in view, the last endpoint or not.
 */
@Composable
private fun Endpoints(endpoints: List<String>, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    val lines = detailLines()
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        endpoints.forEachIndexed { index, endpoint ->
            UntrustedText(
                if (index < endpoints.lastIndex) "$endpoint," else endpoint,
                style = PoctosTheme.type.monoSmall,
                color = colors.textMuted,
                maxLines = lines,
            )
        }
    }
}

@Composable
private fun CertificateLine(row: ClusterRow) {
    val colors = PoctosTheme.colors
    // Not known yet: nothing, rather than "valid until" a date that may have passed.
    val notices = row.certificateNotices ?: return
    val notAfter = row.certificateNotAfter
    if (notAfter != null && notices.none { it.kind == CertificateKind.CLIENT }) {
        Text(
            stringResource(Res.string.home_certificate_valid, isoDate(notAfter)),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
        )
    }
    notices.forEach { notice ->
        // The sentence says it in words; the glyph is the state, so neither colour nor the glyph carries it alone.
        val state = if (notice.expired) HealthState.FAILED else HealthState.WARNING
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StatusGlyph(state, size = 14.dp.scaledLikeText())
            Text(certificateNoticeText(notice), style = MaterialTheme.typography.bodySmall, color = colors.text)
        }
    }
}

@Composable
private fun certificateNoticeText(notice: CertificateNotice): String = stringResource(
    when (notice.kind) {
        CertificateKind.CLIENT -> if (notice.expired) Res.string.home_certificate_expired else Res.string.home_certificate_expires
        CertificateKind.CA -> if (notice.expired) Res.string.home_ca_expired else Res.string.home_ca_expires
    },
    isoDate(notice.notAfter),
)

/** ISO date in UTC: unambiguous in every locale, and what talosctl and openssl show. */
private fun isoDate(instant: Instant): String = instant.toString().take(DATE_LENGTH)

/**
 * Asks before a cluster and its key leave the phone. Drawn by the shell over everything, as an in-window overlay: a
 * sheet on phones, a dialog on wide windows. Removing touches nothing on the cluster.
 */
@Composable
fun RemovalQuestion(
    row: ClusterRow,
    layoutClass: LayoutClass,
    onIntent: (ShellIntent) -> Unit,
    removeFocus: RemoveFocus = remember { RemoveFocus() },
) {
    val colors = PoctosTheme.colors
    // Read only when Remove is pressed, so a question left by Cancel, the scrim, Esc or Back is never recorded.
    val focusInside = remember { mutableStateOf(false) }
    Overlay(
        title = stringResource(Res.string.home_remove_title, UntrustedString.of(row.badge.name).visibleText),
        placement = OverlayPlacement.forPalette(layoutClass),
        onDismiss = { onIntent(ShellIntent.CancelRemoval) },
        modifier = Modifier.onFocusChanged { focusInside.value = it.hasFocus },
        // Over the whole window, whose edges the bars and the camera take part of.
        clear = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) {
        Text(
            // The demo has no certificate and no key to speak of.
            stringResource(if (row.badge.demo) Res.string.demo_remove_body else Res.string.home_remove_body),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textMuted,
            modifier = Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 8.dp),
        )
        WayOutAndAct(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            out = { TextAction(stringResource(Res.string.home_remove_cancel), onClick = { onIntent(ShellIntent.CancelRemoval) }) },
            act = {
                DestructiveButton(
                    onClick = {
                        // Answered with the focus in here, the cluster's Remove goes away: Home then moves the focus to Manage.
                        removeFocus.askedFor = row.badge.id.takeIf { focusInside.value }
                        onIntent(ShellIntent.ConfirmRemoval)
                    },
                    modifier = Modifier.testTag(HomeTags.CONFIRM_REMOVAL),
                ) { Text(stringResource(Res.string.home_remove)) }
            },
        )
    }
}

/**
 * The text scrolls, the button under it does not: it is in view at every font size. Both stand together in the middle while
 * they fit. A short window has no room for a button that stays, so there the rail or the dock adds a cluster
 * ([ShellState.offersAdd]), and this screen is its text.
 */
@Composable
private fun EmptyHome(
    onIntent: (ShellIntent) -> Unit,
    importFocus: FocusRequester,
    leaving: (String) -> Unit,
    listLost: Boolean,
    offersDemo: Boolean,
    demoFailed: Boolean,
) {
    val short = LocalShortWindow.current
    val scroll = rememberScrollState()
    val line = PoctosTheme.colors.line
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Behind the text, so that a swipe beside it scrolls it too. A screen reader has the text itself to scroll.
        Box(Modifier.matchParentSize().clearAndSetSemantics {}) {
            Box(Modifier.fillMaxSize().scrollable(scroll, Orientation.Vertical, reverseDirection = true))
        }
        Column(
            Modifier.padding(horizontal = 24.dp).widthIn(max = Dimensions.ProseMaxWidth),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    // Outside the scroll, so a line that is cut off never touches the button.
                    .padding(bottom = if (short) 0.dp else 16.dp)
                    // The cut can fall between two lines: a hairline says that the text goes on.
                    .drawWithContent {
                        drawContent()
                        if (!short && scroll.canScrollForward) {
                            val y = size.height
                            drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                        }
                    }
                    .verticalScroll(scroll)
                    .padding(top = 24.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (listLost) ListLost(onIntent)
                Icon(
                    PoctosIcons.Cluster,
                    contentDescription = null,
                    tint = PoctosTheme.colors.textMuted,
                    modifier = Modifier.size(32.dp.scaledLikeText()),
                )
                Text(
                    stringResource(Res.string.home_empty_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.screenTitle(),
                )
                Text(
                    stringResource(Res.string.home_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PoctosTheme.colors.textMuted,
                )
                // The focus of the last Remove needs a place here, and without the button this is the only one.
                if (short) {
                    AppActions(
                        onIntent,
                        leaving,
                        Modifier.align(Alignment.CenterHorizontally),
                        about = Modifier.focusRequester(importFocus),
                    )
                }
            }
            if (!short) {
                PrimaryButton(
                    onClick = {
                        leaving(ContextTags.ADD)
                        onIntent(ShellIntent.AddCluster)
                    },
                    modifier = Modifier
                        .align(Alignment.Start)
                        .focusRequester(importFocus)
                        .focusPlace(HomeTags.IMPORT, key = ContextTags.ADD),
                ) {
                    Icon(PoctosIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp.scaledLikeText()))
                    Text(stringResource(Res.string.home_add_cluster), modifier = Modifier.padding(start = 8.dp))
                }
                if (offersDemo) TryDemo(onIntent, leaving, demoFailed, Modifier.align(Alignment.Start).padding(top = 8.dp))
                AppActions(onIntent, leaving, Modifier.padding(top = 12.dp, bottom = 24.dp))
            }
        }
    }
}

/** Of the place on a cluster's Remove. */
private fun removeKey(row: ClusterRow): String = "remove-${row.badge.id.value}"

private const val DATE_LENGTH = 10
private const val TITLE_KEY = "title"
private const val ABOUT_KEY = "about"
private const val LOST_KEY = "list-lost"

/** How long the announcement of a switch holds its text: long enough to be said, short enough to leave no stop. */
private const val ANNOUNCED_FOR_MILLIS = 1_000L
