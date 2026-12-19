package io.github.johnnycube.poctos.ui.context

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.context_home
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The context dock of compact and medium windows: Home, the cluster and the machine in view, at the bottom where the
 * thumb is. While no cluster is open it offers to add one in the cluster's place. It keeps this place and shape on every screen, so the way back to a cluster's machines or to Home is one
 * tap from anywhere.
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
            Row(
                modifier = Modifier.fillMaxWidth().height(Dimensions.DockHeight).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconAction(PoctosIcons.Home, stringResource(Res.string.context_home), actions.onHome, Modifier.focusPlace(ContextTags.HOME))
                // Both chips shrink with an ellipsis when the names are long, each to at most half of the room left.
                val cluster = state.cluster
                if (cluster != null) {
                    ClusterChip(cluster, actions, Modifier.weight(1f, fill = false).focusPlace(ContextTags.CLUSTER))
                } else if (state.offersAdd) {
                    AddClusterChip(actions, Modifier.weight(1f, fill = false).focusPlace(ContextTags.ADD))
                }
                val node = state.node
                if (node != null) NodeChip(node, actions, Modifier.weight(1f, fill = false).focusPlace(ContextTags.NODE))
            }
        }
    }
}
