package io.github.johnnycube.poctos.ui.context

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.context_breadcrumb
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The context breadcrumb on top of expanded windows: cluster › machine, then the cluster's roles in words. Same state
 * as the dock, so resizing a window keeps every value in view.
 */
@Composable
fun ContextBreadcrumb(state: ContextBarState, actions: ContextBarActions, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    val title = stringResource(Res.string.context_breadcrumb)
    Surface(
        color = colors.raised,
        contentColor = colors.text,
        modifier = modifier.fillMaxWidth().semantics {
            isTraversalGroup = true
            paneTitle = title
        },
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.End))
                    .heightIn(min = Dimensions.BreadcrumbHeight)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    // Without an open cluster the path is empty: the rail beside it lists the clusters and holds the + that
                    // adds one, so a chip here would be a second add in the same chrome (pock8s's empty chip picks instead).
                    val cluster = state.cluster ?: return@Row
                    ClusterChip(cluster, actions, Modifier.widthIn(max = 360.dp).focusPlace(ContextTags.CLUSTER))
                    val node = state.node
                    if (node != null) {
                        Icon(
                            PoctosIcons.ChevronRight,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(16.dp.scaledLikeText()),
                        )
                        NodeChip(node, actions, Modifier.widthIn(max = 360.dp).focusPlace(ContextTags.NODE))
                    }
                }
                val cluster = state.cluster
                if (cluster != null) {
                    Text(
                        roleAdviceText(cluster.advice),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textMuted,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
            HorizontalDivider(color = colors.line)
        }
    }
}
