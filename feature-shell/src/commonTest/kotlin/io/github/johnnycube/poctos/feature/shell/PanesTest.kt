package io.github.johnnycube.poctos.feature.shell

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import kotlin.test.Test
import kotlin.test.assertEquals

class PanesTest {
    private val lab = ClusterId("lab")
    private val members = Route.Members(lab)
    private val machine = Route.Machine(lab, "10.0.0.1", "cp-1", controlPlane = true)

    @Test
    fun aMachineSitsBesideItsListFromMediumOn() {
        val stack = DrillStack(members).push(machine)
        assertEquals(Panes(machine), PaneLayout.panesFor(stack, LayoutClass.COMPACT))
        assertEquals(Panes(members, machine), PaneLayout.panesFor(stack, LayoutClass.MEDIUM))
        assertEquals(Panes(members, machine), PaneLayout.panesFor(stack, LayoutClass.EXPANDED))
    }

    @Test
    fun everythingElseIsOnePane() {
        assertEquals(Panes(members), PaneLayout.panesFor(DrillStack(members), LayoutClass.EXPANDED))
        assertEquals(Panes(Route.AddCluster), PaneLayout.panesFor(DrillStack(members).push(Route.AddCluster), LayoutClass.EXPANDED))
        val otherCluster = Route.Machine(ClusterId("other"), "n", "h", controlPlane = false)
        assertEquals(Panes(otherCluster), PaneLayout.panesFor(DrillStack(members).push(otherCluster), LayoutClass.EXPANDED))
    }
}
