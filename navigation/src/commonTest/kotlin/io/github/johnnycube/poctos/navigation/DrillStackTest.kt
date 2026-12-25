package io.github.johnnycube.poctos.navigation

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LogSource
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DrillStackTest {
    private val lab = ClusterId("lab")
    private val members = Route.Members(lab)
    private val cp1 = Route.Machine(lab, "10.20.0.11", "talos-cp-1", controlPlane = true)
    private val worker = Route.Machine(lab, "10.20.0.21", "talos-worker-1", controlPlane = false)

    @Test
    fun drillsAndPopsOneLevelAtATime() {
        val stack = DrillStack(Route.Home).push(members).push(cp1)
        assertEquals(3, stack.size)
        assertEquals(cp1, stack.top)
        assertEquals(listOf(Route.Home, members, cp1), stack.routes)
        assertEquals(members, stack.pop().top)
        assertEquals(Route.Home, stack.pop().pop().top)
    }

    @Test
    fun theRootIsNeverPopped() {
        val root = DrillStack(Route.Home)
        assertFalse(root.canPop)
        assertSame(root, root.pop())
        assertTrue(root.push(members).canPop)
    }

    @Test
    fun replaceTopKeepsTheDepth() {
        val stack = DrillStack(members).push(cp1)
        assertEquals(DrillStack(members, listOf(worker)), stack.replaceTop(worker))
        assertEquals(DrillStack(worker), DrillStack(members).replaceTop(worker))
    }

    @Test
    fun resetStartsOver() {
        assertEquals(DrillStack(Route.AddCluster), DrillStack(members).push(cp1).resetTo(Route.AddCluster))
    }

    @Test
    fun survivesARoundTrip() {
        val stack = DrillStack(Route.Home).push(members).push(cp1).push(Route.AddCluster)
        val json = Json.encodeToString(DrillStack.serializer(), stack)
        assertEquals(stack, Json.decodeFromString(DrillStack.serializer(), json))
    }

    @Test
    fun theSavedFormIsStable() {
        val json = Json.encodeToString(DrillStack.serializer(), DrillStack(members, listOf(cp1)))
        assertEquals(
            """{"root":{"type":"members","cluster":"lab"},"above":[{"type":"machine","cluster":"lab","node":"10.20.0.11",""" +
                """"hostname":"talos-cp-1","controlPlane":true}]}""",
            json,
        )
    }

    @Test
    fun aLogRouteNamesItsMachineAndItsSourceAndNothingOfTheLog() {
        val kubelet = Route.Logs.of(cp1, LogSource.Service("kubelet"))
        val kernel = Route.Logs.of(cp1, LogSource.Kernel)
        assertEquals(cp1, kubelet.machine)
        assertEquals(LogSource.Service("kubelet"), kubelet.source)
        assertEquals(LogSource.Kernel, kernel.source)
        val json = Json.encodeToString(DrillStack.serializer(), DrillStack(members, listOf(cp1, kubelet)))
        assertTrue(
            json.endsWith(
                """{"type":"logs","cluster":"lab","node":"10.20.0.11","hostname":"talos-cp-1","controlPlane":true,""" +
                    """"service":"kubelet"}]}""",
            ),
            json,
        )
        val withKernel = DrillStack(members, listOf(cp1, kernel))
        assertEquals(withKernel, Json.decodeFromString(DrillStack.serializer(), Json.encodeToString(DrillStack.serializer(), withKernel)))
    }

    @Test
    fun anAreaRouteNamesItsMachineAndItsAreaAndNothingTheNodeAnswered() {
        val disks = Route.Area.of(cp1, MachineArea.DISKS)
        assertEquals(cp1, disks.machine)
        val json = Json.encodeToString(DrillStack.serializer(), DrillStack(members, listOf(cp1, disks)))
        assertTrue(
            json.endsWith(
                """{"type":"area","cluster":"lab","node":"10.20.0.11","hostname":"talos-cp-1","controlPlane":true,""" +
                    """"area":"disks"}]}""",
            ),
            json,
        )
        MachineArea.entries.forEach { area ->
            val stack = DrillStack(members, listOf(worker, Route.Area.of(worker, area)))
            assertEquals(stack, Json.decodeFromString(DrillStack.serializer(), Json.encodeToString(DrillStack.serializer(), stack)))
        }
    }

    @Test
    fun settingsAreSavedAsTheirNameAndNothingElse() {
        val stack = DrillStack(Route.Home).push(Route.Settings)
        val json = Json.encodeToString(DrillStack.serializer(), stack)
        assertEquals("""{"root":{"type":"home"},"above":[{"type":"settings"}]}""", json)
        assertEquals(stack, Json.decodeFromString(DrillStack.serializer(), json))
    }

    @Test
    fun aboutAndTheLicenceRoutesAreSavedAsTheirIdAndNothingElse() {
        val stack = DrillStack(Route.Home).push(Route.About).push(Route.Licences).push(Route.LicenceText("bouncycastle"))
        val json = Json.encodeToString(DrillStack.serializer(), stack)
        assertEquals(
            """{"root":{"type":"home"},"above":[{"type":"about"},{"type":"licences"},{"type":"licence","entry":"bouncycastle"}]}""",
            json,
        )
        assertEquals(stack, Json.decodeFromString(DrillStack.serializer(), json))
    }
}
