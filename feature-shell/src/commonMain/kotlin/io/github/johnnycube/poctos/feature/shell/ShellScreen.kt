package io.github.johnnycube.poctos.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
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
 * root, which knows what the list holds. Esc goes back while no text field holds focus.
 */
@Composable
fun ShellScreen(
    state: ShellState,
    onIntent: (ShellIntent) -> Unit,
    modifier: Modifier = Modifier,
    emptyDetail: @Composable (Route) -> Unit = {},
    routeContent: @Composable (Route) -> Unit = {},
) {
    val layoutClass = LocalLayoutClass.current
    val focus = remember { FocusRequester() }
    val removeFocus = remember { RemoveFocus() }
    val actions = remember(onIntent, state.bar.cluster?.id) { actionsOf(state, onIntent) }
    val content: @Composable (Route) -> Unit = { route ->
        if (route == Route.Home) {
            HomeScreen(state.clusters, state.ready, onIntent, managing = state.managing, removeFocus = removeFocus)
        } else {
            routeContent(route)
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .background(PoctosTheme.colors.canvas)
            .testTag(ShellTags.ROOT)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                (event.type == KeyEventType.KeyUp && event.key == Key.Escape).also { if (it) onIntent(ShellIntent.Back) }
            },
    ) {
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
    LaunchedEffect(Unit) { focus.requestFocus() }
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
        Box(modifier.fillMaxWidth().testTag(ShellTags.PRIMARY_PANE)) { pane(panes.primary, primaryHandoff) }
    } else {
        // The list keeps the narrower share beside a machine, which has the long values. Beside the empty pane it has
        // pock8s's share, half on medium and 1.4 to 1 on expanded, so a tablet still shows the table there.
        val listShare = PaneShares.list(layoutClass, machineOpen = secondary != null)
        Row(modifier.fillMaxWidth()) {
            Box(Modifier.weight(listShare).fillMaxHeight().testTag(ShellTags.PRIMARY_PANE)) { pane(panes.primary, primaryHandoff) }
            VerticalDivider(color = PoctosTheme.colors.line)
            Box(Modifier.weight(1f - listShare).fillMaxHeight().testTag(ShellTags.SECONDARY_PANE)) {
                if (secondary != null) pane(secondary, secondaryHandoff) else emptyDetail(panes.primary)
            }
        }
    }
}

/** How much of the window the list takes beside the second pane. */
internal object PaneShares {
    const val MEDIUM_BESIDE_MACHINE = 0.45f
    const val EXPANDED_BESIDE_MACHINE = 0.38f
    const val MEDIUM_BESIDE_EMPTY = 0.5f
    const val EXPANDED_BESIDE_EMPTY = 1.4f / 2.4f

    fun list(layoutClass: LayoutClass, machineOpen: Boolean): Float = when {
        layoutClass == LayoutClass.MEDIUM && machineOpen -> MEDIUM_BESIDE_MACHINE
        layoutClass == LayoutClass.MEDIUM -> MEDIUM_BESIDE_EMPTY
        machineOpen -> EXPANDED_BESIDE_MACHINE
        else -> EXPANDED_BESIDE_EMPTY
    }
}
