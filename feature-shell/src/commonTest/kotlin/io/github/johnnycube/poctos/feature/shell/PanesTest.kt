package io.github.johnnycube.poctos.feature.shell

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.MachineArea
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

    /** A phone held sideways at a large font size is wide, and has no height for two panes with a head each. */
    @Test
    fun aShortWindowShowsOnePane() {
        val stack = DrillStack(members).push(machine)
        for (layout in LayoutClass.entries) assertEquals(Panes(machine), PaneLayout.panesFor(stack, layout, short = true))
        assertEquals(Panes(members), PaneLayout.panesFor(DrillStack(members), LayoutClass.MEDIUM, short = true))
    }

    /** A log sits beside its machine, as the machine beside its list: the services on the left, the log on the right. */
    @Test
    fun aLogSitsBesideItsMachineFromMediumOn() {
        val log = Route.Logs.of(machine, LogSource.Service("kubelet"))
        val stack = DrillStack(members).push(machine).push(log)
        assertEquals(Panes(log), PaneLayout.panesFor(stack, LayoutClass.COMPACT))
        assertEquals(Panes(machine, log), PaneLayout.panesFor(stack, LayoutClass.MEDIUM))
        assertEquals(Panes(machine, log), PaneLayout.panesFor(stack, LayoutClass.EXPANDED))
        val ofAnotherMachine = Route.Logs.of(machine.copy(node = "10.0.0.2"), LogSource.Kernel)
        val stray = DrillStack(members).push(machine).push(ofAnotherMachine)
        assertEquals(Panes(ofAnotherMachine), PaneLayout.panesFor(stray, LayoutClass.EXPANDED))
    }

    /** An area (disks, network, mounts) sits beside its machine as a log does. */
    @Test
    fun anAreaSitsBesideItsMachineFromMediumOn() {
        val disks = Route.Area.of(machine, MachineArea.DISKS)
        val stack = DrillStack(members).push(machine).push(disks)
        assertEquals(Panes(disks), PaneLayout.panesFor(stack, LayoutClass.COMPACT))
        assertEquals(Panes(machine, disks), PaneLayout.panesFor(stack, LayoutClass.MEDIUM))
        assertEquals(Panes(machine, disks), PaneLayout.panesFor(stack, LayoutClass.EXPANDED))
    }

    /** A licence text sits beside the list on expanded windows only: the texts are long, and medium has room for one. */
    @Test
    fun aLicenceTextSitsBesideItsListOnExpandedWindowsOnly() {
        val text = Route.LicenceText("wire")
        val stack = DrillStack(Route.Home).push(Route.Licences).push(text)
        assertEquals(Panes(text), PaneLayout.panesFor(stack, LayoutClass.COMPACT))
        assertEquals(Panes(text), PaneLayout.panesFor(stack, LayoutClass.MEDIUM))
        assertEquals(Panes(Route.Licences, text), PaneLayout.panesFor(stack, LayoutClass.EXPANDED))
        assertEquals(Panes(Route.Licences), PaneLayout.panesFor(DrillStack(Route.Home).push(Route.Licences), LayoutClass.EXPANDED))
        assertEquals(Panes(text), PaneLayout.panesFor(DrillStack(Route.Home).push(text), LayoutClass.EXPANDED))
    }

    /** A member list with no machine open keeps the pane beside it for a placeholder (Q117), where there is room for one. */
    @Test
    fun aListWithNoMachineOpenHasAnEmptyPaneBesideItFromMediumOn() {
        val stack = DrillStack(Route.Home).push(members)
        assertEquals(Panes(members), PaneLayout.panesFor(stack, LayoutClass.COMPACT))
        assertEquals(Panes(members, emptyDetail = true), PaneLayout.panesFor(stack, LayoutClass.MEDIUM))
        assertEquals(Panes(members, emptyDetail = true), PaneLayout.panesFor(stack, LayoutClass.EXPANDED))
    }

    @Test
    fun everythingElseIsOnePane() {
        assertEquals(Panes(Route.Home), PaneLayout.panesFor(DrillStack(Route.Home), LayoutClass.EXPANDED))
        assertEquals(Panes(Route.AddCluster), PaneLayout.panesFor(DrillStack(members).push(Route.AddCluster), LayoutClass.EXPANDED))
        val otherCluster = Route.Machine(ClusterId("other"), "n", "h", controlPlane = false)
        assertEquals(Panes(otherCluster), PaneLayout.panesFor(DrillStack(members).push(otherCluster), LayoutClass.EXPANDED))
    }
}
