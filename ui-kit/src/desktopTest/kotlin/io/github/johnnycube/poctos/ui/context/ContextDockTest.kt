package io.github.johnnycube.poctos.ui.context

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onNodeWithTag
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Where the dock puts the cluster and the machine: side by side, or below each other where a large font leaves no room. */
class ContextDockTest {
    private val cluster = ClusterBadge(ClusterId("homelab"), "homelab", RoleAdvice.READ_ONLY, listOf("os:reader"))

    private fun dock(hostname: String, width: Int, fontScale: Float, block: (dock: Rect, cluster: Rect, machine: Rect) -> Unit) {
        val state = ContextBarState(cluster, NodeBadge("10.20.0.22", hostname, controlPlane = false))
        ScreenshotMatrix.render(
            ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK),
            width = width,
            fontScale = fontScale,
            content = { Box { ContextDock(state, ContextBarActions(), Modifier.testTag(DOCK)) } },
        ) { block(place(DOCK), place(ContextTags.CLUSTER), place(ContextTags.NODE)) }
    }

    private fun SemanticsNodeInteractionsProvider.place(tag: String): Rect = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test
    fun atTheNormalSizeBothStandOnOneLine() = dock("talos-worker-with-a-long-hostname-01", 320, 1f) { dock, cluster, machine ->
        assertEquals(65f, dock.height, "the dock and its line")
        assertEquals(cluster.top, machine.top)
    }

    @Test
    fun atALargeFontTheMachineGetsALineOfItsOwn() = dock("talos-worker-2", 320, 2f) { dock, cluster, machine ->
        assertTrue(machine.top >= cluster.bottom, "$cluster, $machine")
        assertTrue(machine.right <= 320f && cluster.right <= 320f)
        assertTrue(dock.height > 100f, "$dock")
    }

    /** A line of its own is for a name that has no room, not for the font size. */
    @Test
    fun atALargeFontWithRoomBothStayOnOneLine() = dock("w5", 700, 2f) { _, cluster, machine ->
        assertTrue(machine.left >= cluster.right, "$cluster, $machine")
    }

    @Test
    fun aLongNameTakesASecondLineAtALargeFont() {
        var one = 0f
        dock("w5", 320, 2f) { _, _, machine -> one = machine.height }
        dock("garage-worker-with-a-long-hostname-01", 320, 2f) { _, _, machine -> assertTrue(machine.height > one, "$one, $machine") }
    }

    private companion object {
        const val DOCK = "dock"
    }
}
