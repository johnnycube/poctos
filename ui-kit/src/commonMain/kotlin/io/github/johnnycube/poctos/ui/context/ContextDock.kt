package io.github.johnnycube.poctos.ui.context

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.context_home
import io.github.johnnycube.poctos.ui.text.LARGE_FONT_SCALE
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The context dock of compact and medium windows: Home, the cluster and the machine in view, at the bottom where the
 * thumb is. While no cluster is open it offers to add one in the cluster's place. It keeps this place and shape on every screen, so the way back to a cluster's machines or to Home is one
 * tap from anywhere.
 *
 * At a large font size it grows: the machine goes below the cluster where the two do not fit side by side, as in pock8s.
 */
@Composable
fun ContextDock(state: ContextBarState, actions: ContextBarActions, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    Surface(color = colors.raised, contentColor = colors.text, modifier = modifier.fillMaxWidth().semantics { isTraversalGroup = true }) {
        Column(
            Modifier.windowInsetsPadding(
                WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            ),
        ) {
            HorizontalDivider(color = colors.line)
            if (LocalDensity.current.fontScale < LARGE_FONT_SCALE) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(Dimensions.DockHeight).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // Both chips shrink with an ellipsis when the names are long, each to at most half of the room left.
                    HomeAndCluster(state, actions)
                    state.node?.let { NodeChip(it, actions, Modifier.weight(1f, fill = false).focusPlace(ContextTags.NODE)) }
                }
            } else {
                Box(Modifier.fillMaxWidth().heightIn(min = Dimensions.DockHeight), contentAlignment = Alignment.CenterStart) {
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            HomeAndCluster(state, actions)
                        }
                        state.node?.let { NodeChip(it, actions, Modifier.focusPlace(ContextTags.NODE)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.HomeAndCluster(state: ContextBarState, actions: ContextBarActions) {
    IconAction(PoctosIcons.Home, stringResource(Res.string.context_home), actions.onHome, Modifier.focusPlace(ContextTags.HOME))
    val cluster = state.cluster
    if (cluster != null) {
        ClusterChip(cluster, actions, Modifier.weight(1f, fill = false).focusPlace(ContextTags.CLUSTER))
    } else if (state.offersAdd) {
        AddClusterChip(actions, Modifier.weight(1f, fill = false).focusPlace(ContextTags.ADD))
    }
}
