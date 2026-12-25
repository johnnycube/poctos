package io.github.johnnycube.poctos.ui.context

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.context_add_cluster
import io.github.johnnycube.poctos.ui.resources.context_clusters
import io.github.johnnycube.poctos.ui.resources.context_demo
import io.github.johnnycube.poctos.ui.resources.context_home
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The left rail of expanded windows: Home, every cluster as a tile with its role marker, and Add. A tile opens the
 * cluster's machines in one interaction.
 */
@Composable
fun ContextRail(state: ContextBarState, rail: RailState, actions: ContextBarActions, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    // The rail's surface runs under the bars and, on a phone held sideways, beside the camera; its buttons stay clear of both.
    val clear = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
    Surface(color = colors.raised, contentColor = colors.text, modifier = modifier.fillMaxHeight()) {
        Column(
            Modifier
                .fillMaxHeight()
                .semantics { isTraversalGroup = true }
                .windowInsetsPadding(clear)
                .width(Dimensions.RailWidth)
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconAction(PoctosIcons.Home, stringResource(Res.string.context_home), actions.onHome, Modifier.focusPlace(ContextTags.HOME))
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                RailText(
                    stringResource(Res.string.context_clusters),
                    colors.textMuted,
                    Modifier.padding(top = 4.dp, bottom = 2.dp).semantics { heading() },
                )
                rail.clusters.forEach { cluster ->
                    // Keyed, so a tile and its focus belong to the cluster, not to a place another cluster moves into.
                    key(cluster.id) {
                        RailCluster(cluster, active = cluster.id == state.cluster?.id) { actions.onSelectCluster(cluster.id) }
                    }
                }
            }
            if (state.offersAdd) {
                RailAdd(actions.onAddCluster)
            }
        }
    }
}

/** Text in a rail of a fixed width: where its [lines] do not hold it at a large font size, it gets smaller. */
@Composable
private fun RailText(text: String, color: Color, modifier: Modifier = Modifier, lines: Int = 1) = Text(
    text,
    style = MaterialTheme.typography.labelSmall,
    color = color,
    maxLines = lines,
    softWrap = lines > 1,
    textAlign = TextAlign.Center,
    autoSize = TextAutoSize.StepBased(minFontSize = SmallestText, maxFontSize = MaterialTheme.typography.labelSmall.fontSize),
    modifier = modifier,
)

private val SmallestText = 7.sp

/** The one way to add a cluster on a wide window, so it says so in words and not by a plus alone. */
@Composable
private fun RailAdd(onClick: () -> Unit) {
    val colors = PoctosTheme.colors
    Column(
        Modifier
            .focusPlace(ContextTags.ADD)
            .width(Dimensions.RailWidth - 16.dp)
            .heightIn(min = Dimensions.MinTouchTarget)
            .focusRing(colors.accent, PoctosShapes.control)
            .clip(PoctosShapes.control)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Icon(PoctosIcons.Add, contentDescription = null, tint = colors.text, modifier = Modifier.size(22.dp.scaledLikeText()))
        RailText(stringResource(Res.string.context_add_cluster), colors.text, lines = 2)
    }
}

@Composable
private fun RailCluster(cluster: ClusterBadge, active: Boolean, onClick: () -> Unit) {
    val colors = PoctosTheme.colors
    val description = clusterDescription(cluster, ContextTags.railCluster(cluster.name))
    Surface(
        shape = PoctosShapes.control,
        color = if (active) colors.selected else Color.Transparent,
        border = if (active) BorderStroke(2.dp, colors.accent) else BorderStroke(1.dp, colors.outline),
        contentColor = colors.text,
        modifier = Modifier
            .focusPlace(ContextTags.railCluster(cluster.name), key = "rail-${cluster.id.value}")
            .width(Dimensions.RailWidth - 16.dp)
            .heightIn(min = 56.dp)
            .focusRing(colors.accent, PoctosShapes.control)
            .clip(PoctosShapes.control)
            .clickable(role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                selected = active
            },
    ) {
        Box(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                UntrustedText(
                    cluster.name,
                    style = MaterialTheme.typography.labelMedium.let { if (chipLines() > 1) it.copy(textAlign = TextAlign.Center) else it },
                    maxLines = chipLines(),
                    countCut = false,
                )
                if (cluster.demo) RailText(stringResource(Res.string.context_demo), colors.text)
                RoleMarker(cluster.advice, Modifier.size(13.dp.scaledLikeText()))
            }
        }
    }
}
