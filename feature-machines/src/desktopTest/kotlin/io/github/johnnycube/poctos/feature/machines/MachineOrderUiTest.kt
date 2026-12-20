package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The order of the machine's sections, and the place a reader keeps when it changes between one and two columns. */
@OptIn(ExperimentalTestApi::class)
class MachineOrderUiTest {
    private var width by mutableStateOf(NARROW)

    private fun machine(block: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(1000, 420) {
        setContent {
            PoctosTheme {
                Box(Modifier.width(width.dp)) { MachineScreen(MachineSamples.controlPlane, {}, actions = { Text("the actions") }) }
            }
        }
        waitForIdle()
        block()
    }

    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag).getUnclippedBoundsInRoot().top.value

    private fun ComposeUiTest.resize(to: Int) {
        width = to
        waitForIdle()
    }

    /** What is wrong with a machine is above the buttons that change it. */
    @Test
    fun onAPhoneTheServicesFollowTheStatusAndTheActionsAreLast() = machine {
        val order = listOf(
            MachineTags.STATUS,
            MachineTags.SERVICES,
            MachineTags.ETCD,
            MachineTags.RESOURCES,
            MachineTags.AREAS,
            MachineTags.KERNEL_LOG,
            MachineTags.ACTIONS,
        )
        assertEquals(order, order.sortedBy { top(it) })
    }

    /**
     * The same offset is another section in the other order, so the section is kept, in whichever column it stands, and how
     * far into it. etcd ends the second column, which cannot scroll it up to the edge: there it is in sight.
     */
    @Test
    fun aResizeKeepsTheSectionThatIsRead() = listOf(MachineTags.RESOURCES, MachineTags.ETCD).forEach { section ->
        width = NARROW
        machine {
            val edge = top(MachineTags.STATUS)
            onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, top(section) - edge + INTO) }
            waitForIdle()
            assertEquals(edge - INTO, top(section), 1f, "$section after the scroll")
            for (to in listOf(WIDE, NARROW)) {
                resize(to)
                if (to == WIDE && section == MachineTags.ETCD) {
                    onNodeWithTag(section).assertIsDisplayed()
                } else {
                    assertEquals(edge - INTO, top(section), 1f, "$section at $to dp")
                }
            }
        }
    }

    /** A machine looked at from its top stays at its top, in both columns. */
    @Test
    fun aMachineAtItsTopStaysThere() = machine {
        val edge = top(MachineTags.STATUS)
        resize(WIDE)
        assertEquals(listOf(edge, edge), listOf(top(MachineTags.STATUS), top(MachineTags.SERVICES)))
        resize(NARROW)
        assertEquals(edge, top(MachineTags.STATUS))
    }

    private companion object {
        const val NARROW = 400
        const val WIDE = 900
        const val INTO = 10f
    }
}
