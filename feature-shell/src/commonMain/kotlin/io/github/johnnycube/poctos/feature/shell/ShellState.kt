package io.github.johnnycube.poctos.feature.shell

import androidx.compose.runtime.Immutable
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.context.ClusterBadge
import io.github.johnnycube.poctos.ui.context.ContextBarState
import io.github.johnnycube.poctos.ui.context.RailState
import kotlin.time.Instant

/** Everything the shell draws. One state for every size class, so a resize changes placement, never content. */
@Immutable
data class ShellState(
    /** False until the clusters were read once, so Home does not flash its empty state on start. */
    val ready: Boolean = false,
    val bar: ContextBarState = ContextBarState(),
    val rail: RailState = RailState(),
    /** Every imported cluster, for Home. */
    val clusters: List<ClusterRow> = emptyList(),
    val stack: DrillStack = DrillStack(Route.Home),
    /** Set while Home asks whether to remove this cluster. */
    val confirmRemoval: ClusterRow? = null,
    /** Home's Manage mode: each row shows Remove instead of opening its cluster. Only ever true on a Home with clusters. */
    val managing: Boolean = false,
    /** The cluster list was lost with its key, and the user did not say OK to that yet. */
    val listLost: Boolean = false,
    /** The demo cluster was asked for and could not be stored; said where it was asked for, until something else is done. */
    val demoFailed: Boolean = false,
) {
    /** Whether Home and Add cluster offer the demo cluster: only while there is none. */
    val offersDemo: Boolean get() = ready && clusters.none { it.badge.demo }

    /**
     * True while Back has something to do here: close the question, leave Manage, pop a level or go Home. False lets
     * the app close.
     */
    val consumesBack: Boolean get() = confirmRemoval != null || managing || stack.canPop || stack.top != Route.Home

    /**
     * Whether the dock or the rail has Add cluster: one way to add a cluster on one screen. Not while the import is open,
     * and not on a Home without clusters, whose own button is the one thing to do there. In a [short] window that Home has
     * no room for its button, and the dock or the rail has it after all.
     */
    fun offersAdd(short: Boolean): Boolean =
        stack.top != Route.AddCluster && (stack.top != Route.Home || clusters.isNotEmpty() || short)
}

/**
 * A cluster on Home: its badge, where it is reached and how long its certificate lasts, so two clusters with similar
 * names can be told apart and an expiring certificate is seen before it fails.
 */
@Immutable
data class ClusterRow(
    val badge: ClusterBadge,
    /** As stored, but an endpoint written as a URL as the address dialled (`host:port`), whose port is not apid's. */
    val endpoints: List<String>,
    val nodes: List<String>,
    val certificateNotAfter: Instant?,
    /**
     * The client certificate or the CA inside the warning period or expired; empty when both last. Null while
     * they are worked out: then Home says nothing of the certificate, rather than "valid until" a date already past.
     */
    val certificateNotices: List<CertificateNotice>? = emptyList(),
)

sealed interface ShellIntent {
    data object GoHome : ShellIntent

    data object AddCluster : ShellIntent

    /** Try the demo cluster: adds it and opens its machines. The one way it comes to be, and only ever a person's. */
    data object TryDemo : ShellIntent

    /** Home's Settings: the app's own, not a cluster's. */
    data object OpenSettings : ShellIntent

    /** Home's About: what poctos is and who makes it, its links, and the licences of what is in the app. */
    data object OpenAbout : ShellIntent

    data class OpenCluster(val id: ClusterId) : ShellIntent

    /** System back, Esc, the back arrow: closes the question first, then leaves Manage, then pops one level, then goes Home. */
    data object Back : ShellIntent

    /** Home's Manage: the rows show Remove. */
    data object StartManaging : ShellIntent

    /** Done: the rows open their clusters again. */
    data object StopManaging : ShellIntent

    data class RequestRemoval(val id: ClusterId) : ShellIntent

    data object ConfirmRemoval : ShellIntent

    data object CancelRemoval : ShellIntent

    /** OK under Home's word that the cluster list was lost. */
    data object AcknowledgeListLoss : ShellIntent
}
