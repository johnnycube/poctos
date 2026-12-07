package io.github.johnnycube.poctos.ui.context

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.context_add_cluster
import io.github.johnnycube.poctos.ui.resources.context_clusters
import io.github.johnnycube.poctos.ui.resources.context_home
import io.github.johnnycube.poctos.ui.text.UntrustedText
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
    Surface(color = colors.raised, contentColor = colors.text, modifier = modifier.fillMaxHeight().width(Dimensions.RailWidth)) {
        Column(
            // The rail's surface runs under the status and navigation bars; its buttons stay clear of them.
            Modifier.fillMaxSize().semantics { isTraversalGroup = true }.systemBarsPadding().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconAction(PoctosIcons.Home, stringResource(Res.string.context_home), actions.onHome, Modifier.testTag(ContextTags.HOME))
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    stringResource(Res.string.context_clusters),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp).semantics { heading() },
                )
                rail.clusters.forEach { cluster ->
                    // Keyed, so a tile and its focus belong to the cluster, not to a place another cluster moves into.
                    key(cluster.id) {
                        RailCluster(cluster, active = cluster.id == state.cluster?.id) { actions.onSelectCluster(cluster.id) }
                    }
                }
            }
            IconAction(
                PoctosIcons.Add,
                stringResource(Res.string.context_add_cluster),
                actions.onAddCluster,
                Modifier.testTag(ContextTags.ADD),
            )
        }
    }
}

@Composable
private fun RailCluster(cluster: ClusterBadge, active: Boolean, onClick: () -> Unit) {
    val colors = PoctosTheme.colors
    val description = clusterDescription(cluster)
    Surface(
        shape = PoctosShapes.control,
        color = if (active) colors.selected else Color.Transparent,
        border = if (active) BorderStroke(2.dp, colors.accent) else BorderStroke(1.dp, colors.outline),
        contentColor = colors.text,
        modifier = Modifier
            .testTag(ContextTags.railCluster(cluster.name))
            .width(Dimensions.RailWidth - 16.dp)
            .heightIn(min = Dimensions.MinTouchTarget)
            .height(56.dp)
            .focusRing(colors.accent, PoctosShapes.control)
            .clip(PoctosShapes.control)
            .clickable(onClickLabel = description, role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                selected = active
            },
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                UntrustedText(cluster.name, style = MaterialTheme.typography.labelMedium, maxLength = 40)
                RoleMarker(cluster.advice, Modifier.size(13.dp))
            }
        }
    }
}
