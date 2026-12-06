package io.github.johnnycube.poctos.feature.shell

import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.layout.LayoutClass

/** What the content area shows: one route, or a member list with the machine of its selected row beside it. */
data class Panes(val primary: Route, val secondary: Route? = null)

internal object PaneLayout {
    /**
     * Medium and expanded windows put a machine next to the member list it was opened from. The stack stays the same at
     * every size, so rotating back to compact simply shows the machine on its own and Back still returns to the list.
     */
    fun panesFor(stack: DrillStack, layoutClass: LayoutClass): Panes {
        val top = stack.top
        val below = stack.routes.getOrNull(stack.routes.lastIndex - 1)
        return if (layoutClass.showsListAndDetail && top is Route.Machine && below is Route.Members && below.cluster == top.cluster) {
            Panes(primary = below, secondary = top)
        } else {
            Panes(primary = top)
        }
    }
}
