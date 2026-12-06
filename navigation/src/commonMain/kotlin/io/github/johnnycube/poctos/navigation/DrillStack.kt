package io.github.johnnycube.poctos.navigation

import kotlinx.serialization.Serializable

/**
 * The back stack of one top-level destination: a tap drills one level deeper (a cluster, its machines, one machine),
 * Back pops one level, and the root is never popped, so Back on the root leaves the decision to the shell (close
 * the app or go Home) instead of showing an empty screen.
 *
 * Immutable, so a `StateFlow` of it is enough for the UI and a saved copy can never change under the shell's feet.
 * Serializable so the stack survives process death.
 */
@Serializable
data class DrillStack(
    val root: Route,
    /** Routes above [root], oldest first. */
    val above: List<Route> = emptyList(),
) {
    val top: Route get() = above.lastOrNull() ?: root

    val size: Int get() = above.size + 1

    val canPop: Boolean get() = above.isNotEmpty()

    /** Bottom to top, for breadcrumbs. */
    val routes: List<Route> get() = listOf(root) + above

    fun push(route: Route): DrillStack = copy(above = above + route)

    /** Drops the top route. On the root it returns this stack unchanged. */
    fun pop(): DrillStack = if (canPop) copy(above = above.dropLast(1)) else this

    /**
     * Swaps the top route, for example another machine beside the same list, without growing the stack. On the root it replaces the root.
     */
    fun replaceTop(route: Route): DrillStack = if (canPop) copy(above = above.dropLast(1) + route) else DrillStack(route)

    fun resetTo(root: Route): DrillStack = DrillStack(root)
}
