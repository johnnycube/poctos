package io.github.johnnycube.poctos.feature.machines

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import io.github.johnnycube.poctos.domain.model.NetworkDetail
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.assertScrollsBesideItsText
import kotlin.test.Test
import kotlin.test.assertEquals

/** A machine and its parts keep their lines narrower than a wide window, but all of the pane scrolls them. */
class SwipeBesideTest {
    private val manyLinks = NetworkDetail(
        Outcome.Success(Fixtures.links().first().let { link -> (1..40).map { link.copy(id = "veth$it") } }),
        Outcome.Success(Fixtures.addresses().first().let { address -> (1..40).map { address.copy(address = "10.0.0.$it/24") } }),
    )
    private val network = MachineSamples.network.copy(content = AreaContent.Network.of(manyLinks))

    private fun columnWith(tag: String) = hasScrollAction() and hasAnyDescendant(hasTestTag(tag))

    /** Text so large that a window 1200 dp wide keeps one column. */
    @Test
    fun aSwipeBesideAMachineInOneColumnScrollsIt() =
        assertScrollsBesideItsText(columnWith(MachineTags.AREAS), width = 1200, fontScale = 2f) {
            MachineScreen(MachineSamples.controlPlane, {})
        }

    @Test
    fun aSwipeBesideAMachineInTwoColumnsScrollsTheSecond() =
        assertScrollsBesideItsText(columnWith(MachineTags.ETCD), height = 300, width = 1500) {
            MachineScreen(MachineSamples.controlPlane, {})
        }

    @Test
    fun aSwipeBesideAMachineThatIsDownScrollsIt() =
        assertScrollsBesideItsText(columnWith(MachineTags.DOWN), height = 200) { MachineScreen(MachineSamples.down, {}) }

    @Test
    fun aSwipeBesideTheDisksScrollsThem() =
        assertScrollsBesideItsText(hasTestTag(AreaTags.LIST), height = 200) { AreaScreen(MachineSamples.disks, {}) }

    @Test
    fun aSwipeBesideTheMountsScrollsThem() =
        assertScrollsBesideItsText(hasTestTag(AreaTags.LIST), height = 200) { AreaScreen(MachineSamples.mounts, {}) }

    @Test
    fun aSwipeBesideTheNetworkInOneColumnScrollsIt() =
        assertScrollsBesideItsText(hasTestTag(AreaTags.LIST), width = 1200, fontScale = 2f) { AreaScreen(network, {}) }

    @Test
    fun aSwipeBesideTheNetworkInTwoColumnsScrollsTheAddresses() =
        assertScrollsBesideItsText(hasTestTag(AreaTags.ADDRESSES_LIST), width = 1500) { AreaScreen(network, {}) }

    /** The room beside the lines belongs to what scrolls, and makes no line longer. */
    @Test
    fun theLinesOfAMachineStayAsWideAsTheyWere() {
        val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK)
        ScreenshotMatrix.render(expanded, width = 1500, content = { MachineScreen(MachineSamples.controlPlane, {}) }) {
            assertEquals(599.dp, onNodeWithTag(MachineTags.STATUS).getUnclippedBoundsInRoot().width)
            assertEquals(1200.dp, onNodeWithTag(MachineTags.SERVICES).getUnclippedBoundsInRoot().right)
        }
        ScreenshotMatrix.render(expanded, width = 1200, fontScale = 2f, content = { MachineScreen(MachineSamples.controlPlane, {}) }) {
            assertEquals(760.dp, onNodeWithTag(MachineTags.STATUS).getUnclippedBoundsInRoot().width)
        }
        ScreenshotMatrix.render(expanded, width = 1500, content = { AreaScreen(network, {}) }) {
            assertEquals(599.dp, onNodeWithTag(AreaTags.LINKS).getUnclippedBoundsInRoot().width)
            assertEquals(1200.dp, onNodeWithTag(AreaTags.ADDRESSES).getUnclippedBoundsInRoot().right)
        }
    }
}
