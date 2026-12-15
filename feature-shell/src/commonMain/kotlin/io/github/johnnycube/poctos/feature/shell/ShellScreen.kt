package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import io.github.johnnycube.poctos.feature.shell.home.HomeScreen
import io.github.johnnycube.poctos.feature.shell.home.RemovalQuestion
import io.github.johnnycube.poctos.feature.shell.home.RemoveFocus
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.activity.LocalPaneHandoff
import io.github.johnnycube.poctos.ui.activity.PaneHandoff
import io.github.johnnycube.poctos.ui.context.ContextBarActions
import io.github.johnnycube.poctos.ui.context.ContextBreadcrumb
import io.github.johnnycube.poctos.ui.context.ContextDock
import io.github.johnnycube.poctos.ui.context.ContextRail
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.KeyHost
import io.github.johnnycube.poctos.ui.keys.KeyPane
import io.github.johnnycube.poctos.ui.keys.SHELL_RANK
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.keys.offersKeys
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.theme.PoctosTheme

object ShellTags {
    const val ROOT = "shell-root"
    const val PRIMARY_PANE = "shell-primary-pane"
    const val SECONDARY_PANE = "shell-secondary-pane"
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
    keys: ScreenKeys = remember { ScreenKeys() },
    emptyDetail: @Composable (Route) -> Unit = {},
    routeContent: @Composable (Route) -> Unit = {},
) {
    val layoutClass = LocalLayoutClass.current
    val removeFocus = remember { RemoveFocus() }
    val actions = remember(onIntent, state.bar.cluster?.id) { actionsOf(state, onIntent) }
    val content: @Composable (Route) -> Unit = { route ->
        if (route == Route.Home) {
            HomeScreen(
                state.clusters,
                state.ready,
                onIntent,
                managing = state.managing,
                removeFocus = removeFocus,
                asking = state.confirmRemoval?.badge?.id,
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
    ) {
        Box(Modifier.offersKeys(shellKeys(state, onIntent), SHELL_RANK))
        if (layoutClass == LayoutClass.EXPANDED) {
            Row(Modifier.fillMaxSize()) {
                ContextRail(state.bar, state.rail, actions)
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    ContextBreadcrumb(state.bar, actions, Modifier.statusBarsPadding())
                    PaneArea(state, layoutClass, content, emptyDetail, Modifier.weight(1f))
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                PaneArea(state, layoutClass, content, emptyDetail, Modifier.weight(1f).statusBarsPadding())
                ContextDock(state.bar, actions)
            }
        }
        state.confirmRemoval?.let { RemovalQuestion(it, layoutClass, onIntent, removeFocus) }
    }
}

/** What the shell's own keys do now. A cluster that is not there has no key, and on Home there is nothing to go back to. */
private fun shellKeys(state: ShellState, onIntent: (ShellIntent) -> Unit): Map<AppKey, () -> Unit> = buildMap {
    AppKey.clusters.zip(state.rail.clusters).forEach { (key, cluster) -> put(key) { onIntent(ShellIntent.OpenCluster(cluster.id)) } }
    if (state.consumesBack) put(AppKey.BACK) { onIntent(ShellIntent.Back) }
}

private fun actionsOf(state: ShellState, onIntent: (ShellIntent) -> Unit) = ContextBarActions(
    onHome = { onIntent(ShellIntent.GoHome) },
    onCluster = { state.bar.cluster?.let { onIntent(ShellIntent.OpenCluster(it.id)) } },
    onSelectCluster = { onIntent(ShellIntent.OpenCluster(it)) },
    onAddCluster = { onIntent(ShellIntent.AddCluster) },
)

/**
 * One or two panes from the drill stack. Each route keeps its saveable state (scroll position) while it is off screen,
 * so popping back or resizing restores it. Each pane slot has its own [PaneHandoff], so a new machine beside the list
 * can keep showing the old one until its first answer arrives.
 */
@Composable
private fun PaneArea(
    state: ShellState,
    layoutClass: LayoutClass,
    routeContent: @Composable (Route) -> Unit,
    emptyDetail: @Composable (Route) -> Unit,
    modifier: Modifier,
) {
    val panes = PaneLayout.panesFor(state.stack, layoutClass)
    val holder = rememberSaveableStateHolder()
    val primaryHandoff = remember { PaneHandoff() }
    val secondaryHandoff = remember { PaneHandoff() }
    val pane: @Composable (Route, PaneHandoff) -> Unit = { route, handoff ->
        CompositionLocalProvider(LocalPaneHandoff provides handoff) {
            holder.SaveableStateProvider(route.toString()) { routeContent(route) }
        }
    }
    val secondary = panes.secondary
    if (secondary == null && !panes.emptyDetail) {
        KeyPane(0, modifier.fillMaxWidth().testTag(ShellTags.PRIMARY_PANE)) { pane(panes.primary, primaryHandoff) }
    } else {
        // The list keeps the narrower share beside a machine, which has the long values. On medium the empty pane gets the
        // same share, so opening a machine moves nothing; on expanded the list has pock8s's 1.4 to 1 beside the empty
        // pane, so a tablet shows the table, and goes to its rows when a machine opens.
        val listShare = PaneShares.list(layoutClass, machineOpen = secondary != null)
        Row(modifier.fillMaxWidth()) {
            KeyPane(0, Modifier.weight(listShare).fillMaxHeight().testTag(ShellTags.PRIMARY_PANE)) { pane(panes.primary, primaryHandoff) }
            VerticalDivider(color = PoctosTheme.colors.line)
            val beside = Modifier.weight(1f - listShare).fillMaxHeight().testTag(ShellTags.SECONDARY_PANE)
            // The empty pane has nothing to press, so it is no place for the focus.
            if (secondary != null) {
                KeyPane(1, beside) { pane(secondary, secondaryHandoff) }
            } else {
                Box(beside) { emptyDetail(panes.primary) }
            }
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
