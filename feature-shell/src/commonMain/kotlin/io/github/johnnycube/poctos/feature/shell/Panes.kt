package io.github.johnnycube.poctos.feature.shell

import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.MachineChild
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.layout.LayoutClass

/**
 * What the content area shows: one route, a member list with the machine of its selected row beside it, or a machine
 * with one of its logs or areas (disks, network, mounts) beside it.
 */
data class Panes(val primary: Route, val secondary: Route? = null)

internal object PaneLayout {
    /**
     * Medium and expanded windows put a machine next to the member list it was opened from, and a log or an area
     * (disks, network, mounts) next to the machine it was opened from: the same list and detail, one level deeper. The
     * stack stays the same at every size, so rotating back to compact simply shows the top on its own and Back still
     * returns to what was beside it.
     */
    fun panesFor(stack: DrillStack, layoutClass: LayoutClass): Panes {
        val top = stack.top
        val below = stack.routes.getOrNull(stack.routes.lastIndex - 1)
        val besideItsList = when (top) {
            is Route.Machine -> below is Route.Members && below.cluster == top.cluster
            is MachineChild -> below == top.machine
            else -> false
        }
        return if (layoutClass.showsListAndDetail && besideItsList && below != null) {
            Panes(primary = below, secondary = top)
        } else {
            Panes(primary = top)
        }
    }
}
