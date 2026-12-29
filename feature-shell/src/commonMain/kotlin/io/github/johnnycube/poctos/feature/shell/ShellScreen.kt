package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.feature.shell.home.HomeScreen
import io.github.johnnycube.poctos.feature.shell.home.RemovalQuestion
import io.github.johnnycube.poctos.feature.shell.home.RemoveFocus
import io.github.johnnycube.poctos.feature.shell.resources.Res
import io.github.johnnycube.poctos.feature.shell.resources.demo_band
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.activity.LocalPaneHandoff
import io.github.johnnycube.poctos.ui.activity.PaneHandoff
import io.github.johnnycube.poctos.ui.context.ContextBarActions
import io.github.johnnycube.poctos.ui.context.ContextBreadcrumb
import io.github.johnnycube.poctos.ui.context.ContextDock
import io.github.johnnycube.poctos.ui.context.ContextRail
import io.github.johnnycube.poctos.ui.context.ContextTags
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.FocusMemory
import io.github.johnnycube.poctos.ui.keys.KeyHost
import io.github.johnnycube.poctos.ui.keys.KeyPane
import io.github.johnnycube.poctos.ui.keys.SHELL_RANK
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.keys.offersKeys
import io.github.johnnycube.poctos.ui.keys.readBeforePanes
import io.github.johnnycube.poctos.ui.keys.rememberFocusMemory
import io.github.johnnycube.poctos.ui.keys.silentWhile
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalShortWindow
import io.github.johnnycube.poctos.ui.layout.LowWindow
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

object ShellTags {
    const val ROOT = "shell-root"
    const val PRIMARY_PANE = "shell-primary-pane"
    const val SECONDARY_PANE = "shell-secondary-pane"
    const val DEMO_BAND = "shell-demo-band"
}

/**
 * The adaptive shell, stateless (`XScreen(state, onIntent)`). Compact and medium windows get the context dock at the
 * bottom, medium and expanded put a machine beside the member list; expanded windows get the rail and the breadcrumb
 * instead of the dock. The model is the same at every size: one drill stack.
 *
 * [routeContent] draws the routes of the feature modules, plugged in by the composition root; Home is the shell's own.
 * [emptyDetail] draws the pane beside a list whose detail is not open ([Panes.emptyDetail]), also by the composition
 * root, which knows what the list holds.
 *
 * [keys] are the keys that work now ([AppKey]); the composition root passes its own to show them in Android's overview.
 * The shell answers Ctrl with 1 to 9, the cluster of that place in the rail and on Home at every window size, as
 * pock8s does, and Esc, which goes back where no screen has a step of its own to go back.
 */
@Composable
fun ShellScreen(
    state: ShellState,
    onIntent: (ShellIntent) -> Unit,
    modifier: Modifier = Modifier,
    keys: ScreenKeys = rememberFocusMemory().let { memory -> remember { ScreenKeys(memory = memory) } },
    emptyDetail: @Composable (Route) -> Unit = {},
    routeContent: @Composable (Route) -> Unit = {},
) {
    val layoutClass = LocalLayoutClass.current
    val short = LocalShortWindow.current
    val screens = remember(state.stack) { screensOf(state.stack) }
    val removeFocus = remember { RemoveFocus() }
    val actions = remember(onIntent, state.bar.cluster?.id, state.stack.top) { actionsOf(state, onIntent, keys.memory) }
    val bar = state.bar.copy(offersAdd = state.offersAdd(short))
    val content: @Composable (Route) -> Unit = { route ->
        if (route == Route.Home) {
            HomeScreen(
                state.clusters,
                state.ready,
                onIntent,
                managing = state.managing,
                removeFocus = removeFocus,
                asking = state.confirmRemoval?.badge?.id,
                listLost = state.listLost,
                offersDemo = state.offersDemo,
                demoFailed = state.demoFailed,
            )
        } else {
            routeContent(route)
        }
    }
    KeyHost(
        keys,
        modifier
            .fillMaxSize()
            .background(PoctosTheme.colors.canvas)
            .testTag(ShellTags.ROOT),
        screens = screens,
    ) {
        Box(Modifier.offersKeys(shellKeys(state, onIntent), SHELL_RANK))
        // The bars, and on a phone held sideways the camera, which would stand in the middle of a line.
        val clear = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val rail = usesRail(layoutClass, short)
        val typing = rememberTypingInLittleHeight()
        // While a sheet or a question is open: it covers its own pane only, and a screen reader could walk on into these.
        val chrome = Modifier.silentWhile(keys.coversPane(null))
        // One place for the panes in every layout, with the rail or with the dock: saved state is found again by its place.
        Row(Modifier.fillMaxSize()) {
            if (rail) ContextRail(bar, state.rail, actions, chrome)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (rail && !typing) {
                    Box(Modifier.windowInsetsPadding(clear.only(WindowInsetsSides.Top))) { ContextBreadcrumb(bar, actions, chrome) }
                }
                // Where the window has no height to give, the word in the chip or the rail says it alone.
                val band = state.bar.cluster?.demo == true && !short && !typing
                if (band) {
                    val beside = if (rail) WindowInsetsSides.End else WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                    DemoBand(clear.only(beside), Modifier.testTag(ShellTags.DEMO_BAND).then(chrome))
                }
                // With the dock the dock keeps clear of the bar at the bottom; with the rail nothing stands below the panes.
                val edges = when {
                    !rail && band -> WindowInsetsSides.Horizontal
                    !rail -> WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                    typing -> WindowInsetsSides.End + WindowInsetsSides.Vertical
                    else -> WindowInsetsSides.End + WindowInsetsSides.Bottom
                }
                PaneArea(
                    state,
                    screens,
                    layoutClass,
                    content,
                    emptyDetail,
                    Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(clear.only(edges)),
                    keys,
                )
                if (!rail) ContextDock(bar, actions, chrome)
            }
        }
        state.confirmRemoval?.let { RemovalQuestion(it, layoutClass, onIntent, removeFocus) }
    }
}

/**
 * Says above the screens of the demo cluster what they show. One stop for a screen reader, the first one, before the title of the
 * screen, and quiet: it does not change, so it interrupts nothing. Its surface runs under the bars, its text stays clear of them ([clear]).
 */
@Composable
private fun DemoBand(clear: WindowInsets, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    Column(modifier.readBeforePanes().fillMaxWidth().background(colors.raised)) {
        Text(
            stringResource(Res.string.demo_band),
            style = MaterialTheme.typography.labelMedium,
            color = colors.text,
            modifier = Modifier.windowInsetsPadding(clear).padding(horizontal = Dimensions.ScreenInset, vertical = 6.dp),
        )
        HorizontalDivider(color = colors.line)
    }
}

/** The rail where the window is wide; also in a short one that is wide enough, where a dock would take a row of the list. */
private fun usesRail(layoutClass: LayoutClass, short: Boolean): Boolean =
    layoutClass == LayoutClass.EXPANDED || (short && layoutClass == LayoutClass.MEDIUM)

/** The on-screen keyboard is open in a window so low that it leaves a few lines: the breadcrumb gives its place to them. */
@Composable
private fun rememberTypingInLittleHeight(): Boolean {
    val density = LocalDensity.current
    val low = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } < LowWindow
    val ime = WindowInsets.ime
    val open by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    return low && open
}

/**
 * The open screens by name, the top one last. Home is always the first: every other root goes back to it, so it keeps
 * the row it was left by.
 */
private fun screensOf(stack: DrillStack): List<String> =
    (if (stack.root == Route.Home) stack.routes else listOf(Route.Home) + stack.routes).map { it.toString() }

/** What the shell's own keys do now. A cluster that is not there has no key, and on Home there is nothing to go back to. */
private fun shellKeys(state: ShellState, onIntent: (ShellIntent) -> Unit): Map<AppKey, () -> Unit> = buildMap {
    AppKey.clusters.zip(state.rail.clusters).forEach { (key, cluster) -> put(key) { onIntent(ShellIntent.OpenCluster(cluster.id)) } }
    if (state.consumesBack) put(AppKey.BACK) { onIntent(ShellIntent.Back) }
}

private fun actionsOf(state: ShellState, onIntent: (ShellIntent) -> Unit, memory: FocusMemory) = ContextBarActions(
    onHome = {
        memory.startsAnew(Route.Home.toString())
        onIntent(ShellIntent.GoHome)
    },
    onCluster = { state.bar.cluster?.let { onIntent(ShellIntent.OpenCluster(it.id)) } },
    onSelectCluster = { onIntent(ShellIntent.OpenCluster(it)) },
    onAddCluster = {
        memory.leavingBy(state.stack.top.toString(), ContextTags.ADD)
        onIntent(ShellIntent.AddCluster)
    },
)

/**
 * One or two panes from the drill stack. Each route keeps its saveable state (scroll position, an open sort sheet) while it
 * is off screen, so popping back, resizing or turning the device restores it, until the route is closed: opened again it
 * starts at its top. Each pane slot has its own [PaneHandoff], so a new machine beside the list can keep showing the old one
 * until its first answer arrives.
 *
 * Saved state is found again by its place in the composition, so a screen has the same one alone, first and second: one
 * loop draws them, by their route.
 */
@Composable
private fun PaneArea(
    state: ShellState,
    screens: List<String>,
    layoutClass: LayoutClass,
    routeContent: @Composable (Route) -> Unit,
    emptyDetail: @Composable (Route) -> Unit,
    modifier: Modifier,
    keys: ScreenKeys,
) {
    val panes = PaneLayout.panesFor(state.stack, layoutClass, LocalShortWindow.current)
    val holder = rememberSaveableStateHolder()
    val before = remember { mutableStateOf(screens) }
    LaunchedEffect(screens) {
        (before.value - screens.toSet()).forEach(holder::removeState)
        before.value = screens
    }
    val handoffs = remember { listOf(PaneHandoff(), PaneHandoff()) }
    val secondary = panes.secondary
    // The list keeps the narrower share beside a machine, which has the long values. On medium the empty pane gets the
    // same share, so opening a machine moves nothing; on expanded the list has pock8s's 1.4 to 1 beside the empty
    // pane, so a tablet shows the table, and goes to its rows when a machine opens.
    val listShare = PaneShares.list(layoutClass, machineOpen = secondary != null)
    val shares = if (secondary != null || panes.emptyDetail) listOf(listShare, 1f - listShare) else listOf(1f)
    Row(modifier) {
        listOfNotNull(panes.primary, secondary).forEachIndexed { rank, route ->
            key(route.toString()) {
                if (rank > 0) VerticalDivider(color = PoctosTheme.colors.line)
                val tag = if (rank == 0) ShellTags.PRIMARY_PANE else ShellTags.SECONDARY_PANE
                val reach = Modifier.silentWhile(keys.coversPane(rank))
                KeyPane(rank, Modifier.weight(shares[rank]).fillMaxHeight().testTag(tag).then(reach), route.toString()) {
                    CompositionLocalProvider(LocalPaneHandoff provides handoffs[rank]) {
                        holder.SaveableStateProvider(route.toString()) { routeContent(route) }
                    }
                }
            }
        }
        // The empty pane has nothing to press, so it is no place for the focus.
        if (secondary == null && panes.emptyDetail) {
            VerticalDivider(color = PoctosTheme.colors.line)
            val reach = Modifier.silentWhile(keys.coversPane(1))
            Box(Modifier.weight(shares[1]).fillMaxHeight().testTag(ShellTags.SECONDARY_PANE).then(reach)) { emptyDetail(panes.primary) }
        }
    }
}

/** How much of the window the list takes beside the second pane. */
internal object PaneShares {
    const val MEDIUM = 0.45f
    const val EXPANDED_BESIDE_MACHINE = 0.38f
    const val EXPANDED_BESIDE_EMPTY = 1.4f / 2.4f

    fun list(layoutClass: LayoutClass, machineOpen: Boolean): Float = when {
        layoutClass == LayoutClass.MEDIUM -> MEDIUM
        machineOpen -> EXPANDED_BESIDE_MACHINE
        else -> EXPANDED_BESIDE_EMPTY
    }
}
