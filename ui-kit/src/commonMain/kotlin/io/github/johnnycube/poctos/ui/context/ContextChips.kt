package io.github.johnnycube.poctos.ui.context

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.ui.chips.ContextChip
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.context_add_cluster
import io.github.johnnycube.poctos.ui.resources.context_demo
import io.github.johnnycube.poctos.ui.resources.context_machines
import io.github.johnnycube.poctos.ui.text.LARGE_FONT_SCALE
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration

/** Test tags of the context chips, shared by the dock and the breadcrumb so tests find them at every width. */
object ContextTags {
    const val CLUSTER = "context-cluster"
    const val NODE = "context-node"
    const val HOME = "context-home"

    /** Add cluster: in the dock while no cluster is open, and in the rail. The same place for the focus in both. */
    const val ADD = "context-add"

    fun railCluster(name: String): String = "rail-cluster-$name"
}

/**
 * The marker of what a cluster's identity may do: a lock for read-only, the warning glyph in the warning colour for
 * anything more. Never colour alone: the glyph differs and the chip's description says it in words.
 */
@Composable
fun RoleMarker(advice: RoleAdvice, modifier: Modifier = Modifier.size(15.dp.scaledLikeText())) {
    val colors = PoctosTheme.colors
    when (advice) {
        RoleAdvice.READ_ONLY -> Icon(PoctosIcons.Lock, contentDescription = null, modifier = modifier, tint = colors.textMuted)
        RoleAdvice.MORE_THAN_READ, RoleAdvice.UNKNOWN_ROLE, RoleAdvice.ADMIN ->
            Icon(PoctosIcons.Insecure, contentDescription = null, modifier = modifier, tint = colors.status(HealthState.WARNING))
        RoleAdvice.NO_ROLE -> Icon(PoctosIcons.Blocked, contentDescription = null, modifier = modifier, tint = colors.textMuted)
    }
}

/** The word Demo in an outline, beside the name of the demo cluster: a word, so nobody has to know a colour or a sign. */
@Composable
fun DemoMark(modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    Text(
        stringResource(Res.string.context_demo),
        style = MaterialTheme.typography.labelSmall,
        color = colors.text,
        maxLines = 1,
        softWrap = false,
        modifier = modifier.border(1.dp, colors.outline, PoctosShapes.control).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** The lines a name gets in the chrome: one, and two at a large font size, where one holds a few letters only. */
@Composable
@ReadOnlyComposable
internal fun chipLines(): Int = if (LocalDensity.current.fontScale >= LARGE_FONT_SCALE) 2 else 1

/** Add cluster, in the cluster chip's place while no cluster is open: where the thumb is, on Home and everywhere else. */
@Composable
internal fun AddClusterChip(actions: ContextBarActions, modifier: Modifier = Modifier) {
    val label = stringResource(Res.string.context_add_cluster)
    ContextChip(description = label, onClick = actions.onAddCluster, modifier = modifier) {
        Icon(PoctosIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp.scaledLikeText()))
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = chipLines())
    }
}

/** Cluster chip: the context name and the role marker. A tap goes to the cluster's machines. */
@Composable
fun ClusterChip(cluster: ClusterBadge, actions: ContextBarActions, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    ContextChip(
        description = clusterDescription(cluster, ContextTags.CLUSTER),
        onClick = actions.onCluster,
        clickLabel = stringResource(Res.string.context_machines),
        modifier = modifier,
    ) {
        // The word Demo and the time of an open window leave the name too little of a narrow dock: then the symbol goes.
        if (!cluster.demo || cluster.writeWindowLeft == null) {
            Icon(PoctosIcons.Cluster, contentDescription = null, modifier = Modifier.size(15.dp.scaledLikeText()), tint = colors.textMuted)
        }
        UntrustedText(
            cluster.name,
            style = PoctosTheme.type.code,
            maxLines = chipLines(),
            countCut = false,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (cluster.demo) DemoMark()
        // An open write window takes the role marker's place: the role allowed it, and the time left matters more now.
        cluster.writeWindowLeft?.let { WriteWindowMark(it) } ?: RoleMarker(cluster.advice)
    }
}

/**
 * An open write window on the cluster chip: the power symbol and the time left, in the warning colour and with a word,
 * never colour alone. The chip's description says it in full.
 */
@Composable
fun WriteWindowMark(left: Duration, modifier: Modifier = Modifier) {
    val warning = PoctosTheme.colors.status(HealthState.WARNING)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(PoctosIcons.Power, contentDescription = null, modifier = Modifier.size(14.dp.scaledLikeText()), tint = warning)
        Text(windowClock(left), style = PoctosTheme.type.monoSmall, color = warning)
    }
}

/**
 * Machine chip: the hostname, with `cp` for a control plane node. A tap goes back to the cluster's machines, where
 * another one is one tap away.
 */
@Composable
fun NodeChip(node: NodeBadge, actions: ContextBarActions, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    ContextChip(
        description = nodeDescription(node),
        onClick = actions.onCluster,
        clickLabel = stringResource(Res.string.context_machines),
        modifier = modifier,
    ) {
        Icon(PoctosIcons.Node, contentDescription = null, modifier = Modifier.size(15.dp.scaledLikeText()), tint = colors.textMuted)
        UntrustedText(
            node.hostname,
            style = PoctosTheme.type.mono,
            maxLines = chipLines(),
            countCut = false,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (node.controlPlane) Text("cp", style = PoctosTheme.type.monoSmall, color = colors.textMuted)
    }
}
