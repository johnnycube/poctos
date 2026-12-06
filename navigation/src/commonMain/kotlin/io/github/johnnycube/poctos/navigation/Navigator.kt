package io.github.johnnycube.poctos.navigation

import kotlinx.coroutines.flow.StateFlow

/**
 * What features and ViewModels use to move. Implemented once in the shell, so features never depend on each other.
 */
interface Navigator {
    val stack: StateFlow<DrillStack>

    /**
     * Goes to a top-level destination (dock, rail, Home): the stack is replaced with [route] as its
     * root, because a new destination is a new place, not one level deeper. Already there, it does nothing.
     */
    fun navigate(route: Route)

    /** One level deeper from the current screen: pushes [route]. */
    fun drill(route: Route)

    /** Swaps the top route without growing the stack: another machine beside the same member list. */
    fun replaceTop(route: Route)

    /** Pops one level. False on the root, so the shell decides what Back means there. */
    fun back(): Boolean

    /** Replaces the whole stack, for example after unlock or when the shown cluster was removed. */
    fun reset(root: Route)
}
