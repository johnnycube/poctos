package io.github.johnnycube.poctos.ui.context

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.ui.keys.heldWhileRead
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.context_cluster_description
import io.github.johnnycube.poctos.ui.resources.context_demo_description
import io.github.johnnycube.poctos.ui.resources.context_node_control_plane
import io.github.johnnycube.poctos.ui.resources.context_node_description
import io.github.johnnycube.poctos.ui.resources.context_node_worker
import io.github.johnnycube.poctos.ui.resources.role_advice_admin
import io.github.johnnycube.poctos.ui.resources.role_advice_more
import io.github.johnnycube.poctos.ui.resources.role_advice_none
import io.github.johnnycube.poctos.ui.resources.role_advice_reader
import io.github.johnnycube.poctos.ui.resources.role_advice_unknown
import io.github.johnnycube.poctos.ui.resources.write_window_description
import io.github.johnnycube.poctos.ui.spoken.spokenTimeLeft
import io.github.johnnycube.poctos.ui.text.UntrustedString
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration

/**
 * A cluster as the chrome shows it: the context name and what its identity may do. Built from the domain's
 * `TalosCluster` by the shell. The name comes from a talosconfig, so it is drawn as untrusted text.
 */
@Immutable
data class ClusterBadge(
    val id: ClusterId,
    val name: String,
    val advice: RoleAdvice,
    /** The certificate's roles as Talos names them (`os:reader`), for descriptions and the rail. */
    val roles: List<String>,
    /** How long this cluster's write window stays open; null while it is closed (spec, "The write window"). */
    val writeWindowLeft: Duration? = null,
    /** The demo cluster, which every chrome says in words ([DemoMark]), since its name could be a real cluster's. */
    val demo: Boolean = false,
)

/** The machine in view: what the `node` metadata names, its hostname and whether it runs etcd. */
@Immutable
data class NodeBadge(val node: String, val hostname: String, val controlPlane: Boolean)

/**
 * What the dock, the rail and the breadcrumb show. One state for all three, so a window resized from compact to
 * expanded shows the same values in the other chrome.
 */
@Immutable
data class ContextBarState(
    /** Null on Home and while adding a cluster. */
    val cluster: ClusterBadge? = null,
    /** Null on the member list. */
    val node: NodeBadge? = null,
    /** False where the screen itself is about adding a cluster: the chrome then offers no second way to it. */
    val offersAdd: Boolean = true,
)

/** What the rail lists on expanded windows: every cluster. */
@Immutable
data class RailState(val clusters: List<ClusterBadge> = emptyList())

/** Callbacks of the context chrome. Plain lambdas, so a stateless screen forwards them as intents. */
@Immutable
class ContextBarActions(
    val onHome: () -> Unit = {},
    /** The cluster chip: back to the cluster's machines. */
    val onCluster: () -> Unit = {},
    /** The rail: open another cluster in one interaction. */
    val onSelectCluster: (ClusterId) -> Unit = {},
    val onAddCluster: () -> Unit = {},
)

/** The words for a role advice, the same in the chrome, on Home and in the import review. */
@Composable
fun roleAdviceText(advice: RoleAdvice): String = stringResource(
    when (advice) {
        RoleAdvice.READ_ONLY -> Res.string.role_advice_reader
        RoleAdvice.MORE_THAN_READ -> Res.string.role_advice_more
        RoleAdvice.ADMIN -> Res.string.role_advice_admin
        RoleAdvice.UNKNOWN_ROLE -> Res.string.role_advice_unknown
        RoleAdvice.NO_ROLE -> Res.string.role_advice_none
    },
)

/** A name from a file or a machine is said as it is drawn, with its escapes. */
private fun spokenName(name: String): String = UntrustedString.of(name).visibleText

/** Of the chip or tile [tag]; the time a write window has left stands still while a screen reader is on it. */
@Composable
internal fun clusterDescription(cluster: ClusterBadge, tag: String): String {
    val words = if (cluster.demo) Res.string.context_demo_description else Res.string.context_cluster_description
    val described = stringResource(words, spokenName(cluster.name), roleAdviceText(cluster.advice))
    val window = cluster.writeWindowLeft ?: return described
    return described + ", " + stringResource(Res.string.write_window_description, heldWhileRead(tag, spokenTimeLeft(window)))
}

/** `9:41`: minutes and seconds of a write window. Rounded up, so it never shows 0:00 while the window is open. */
fun windowClock(left: Duration): String {
    val seconds = (left.inWholeMilliseconds + 999) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

@Composable
internal fun nodeDescription(node: NodeBadge): String = stringResource(
    Res.string.context_node_description,
    spokenName(node.hostname),
    stringResource(if (node.controlPlane) Res.string.context_node_control_plane else Res.string.context_node_worker),
)
