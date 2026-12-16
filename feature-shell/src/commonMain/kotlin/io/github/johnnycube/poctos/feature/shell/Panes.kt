package io.github.johnnycube.poctos.feature.shell

import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.MachineChild
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.layout.LayoutClass

/**
 * What the content area shows: one route, a member list with the machine of its selected row beside it, or a machine
 * with one of its logs or areas (disks, network, mounts) beside it. [emptyDetail]: a member list with no machine open
 * on a window that has the room for one, so the pane beside it says so (Q117), as pock8s's list beside its detail does.
 */
data class Panes(val primary: Route, val secondary: Route? = null, val emptyDetail: Boolean = false)

internal object PaneLayout {
    /**
     * Medium and expanded windows put a machine next to the member list it was opened from, and a log or an area
     * (disks, network, mounts) next to the machine it was opened from: the same list and detail, one level deeper. The
     * stack stays the same at every size, so rotating back to compact simply shows the top on its own and Back still
     * returns to what was beside it. A licence text sits beside its list on expanded windows only. A [short] window has
     * no height for two heads and two lists: it shows one pane, however wide it is.
     */
    fun panesFor(stack: DrillStack, layoutClass: LayoutClass, short: Boolean = false): Panes {
        val top = stack.top
        val below = stack.routes.getOrNull(stack.routes.lastIndex - 1)
        // The licence list is short and its texts are long: beside each other only where there is room for both.
        val hasRoom = !short &&
            if (top is Route.LicenceText) layoutClass == LayoutClass.EXPANDED else layoutClass.showsListAndDetail
        val besideItsList = when (top) {
            is Route.Machine -> below is Route.Members && below.cluster == top.cluster
            is MachineChild -> below == top.machine
            is Route.LicenceText -> below == Route.Licences
            else -> false
        }
        return if (hasRoom && besideItsList && below != null) {
            Panes(primary = below, secondary = top)
        } else if (hasRoom && top is Route.Members) {
            // Two panes before a machine is open too, the second saying what opens there; their shares are in PaneShares.
            Panes(primary = top, emptyDetail = true)
        } else {
            Panes(primary = top)
        }
    }
}
