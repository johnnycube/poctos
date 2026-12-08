package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import com.sun.management.OperatingSystemMXBean
import io.github.johnnycube.poctos.domain.model.NetworkDetail
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

/**
 * M4: a node with 10,000 links (a host of many pods, each with its veth) opens and scrolls without work proportional
 * to its length: the area keeps the first [AREA_ITEMS_SHOWN] and composes only the rows on screen.
 */
@OptIn(ExperimentalTestApi::class)
class AreasPerformanceTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)

    @Test
    fun tenThousandLinksScrollWithinBudget() {
        val link = Fixtures.links().first { it.id == "cni0" }
        val links = (0 until 10_000).map { link.copy(id = "veth$it", kind = "veth") }
        var shown by mutableStateOf(MachineSamples.network)
        ScreenshotMatrix.render(compact, height = 900, content = { AreaScreen(shown, {}) }) {
            // The theme, the fonts and the first frame are ready; from here on only the answer and the scrolling count.
            val start = cpuNow()
            val content = AreaContent.Network.of(NetworkDetail(Outcome.Success(links), Outcome.Success(Fixtures.addresses())))
            shown = MachineSamples.network.copy(content = content)
            waitForIdle()
            val list = onNodeWithTag(AreaTags.LIST)
            for (index in 0 until AREA_ITEMS_SHOWN step 25) list.performScrollToIndex(index)
            list.performScrollToKey("link-more")
            onNodeWithText("9500 more not shown", substring = true).assertIsDisplayed()
            list.performScrollToKey("address:lo/::1/128")
            onNodeWithTag(AreaTags.address("::1/128")).assertIsDisplayed()
            val elapsed = cpuNow() - start
            assertTrue(elapsed < CPU_BUDGET, "jumps through 10,000 links took $elapsed of CPU")
        }
    }

    private fun cpuNow(): Duration =
        (ManagementFactory.getOperatingSystemMXBean() as OperatingSystemMXBean).processCpuTime.nanoseconds

    private companion object {
        /**
         * The JIT and the garbage collector count as well, so 21 jumps through a lazy list of 500 take a few seconds of
         * CPU on a laptop; composing 10,000 rows would take several times that.
         */
        val CPU_BUDGET: Duration = 8.seconds
    }
}
