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
import io.github.johnnycube.poctos.domain.model.NetworkDetail
import io.github.johnnycube.poctos.domain.model.NetworkLink
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.time.Duration

/**
 * A node with 10,000 links (a host of many pods, each with its veth) opens and scrolls without work proportional
 * to its length: the area keeps the first [AREA_ITEMS_SHOWN] and composes only the rows on screen.
 */
@OptIn(ExperimentalTestApi::class)
class AreasPerformanceTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)

    /**
     * Three checks that do not depend on the machine's speed (see [Budget]): the list composes the rows on screen only,
     * the answer and the jumps cost about what they cost for 300 links, and a ceiling far above both.
     */
    @Test
    fun tenThousandLinksScrollWithinBudget() {
        val link = Fixtures.links().first { it.id == "cni0" }
        fun links(count: Int) = (0 until count).map { link.copy(id = "veth$it", kind = "veth") }
        val few = links(300)
        val many = links(10_000)
        var shown by mutableStateOf(MachineSamples.network)
        ScreenshotMatrix.render(compact, height = 900, content = { AreaScreen(shown, {}) }) {
            // The theme, the fonts and the first frame are ready; from here on only the answer and the scrolling count.
            fun measure(all: List<NetworkLink>, more: Boolean, runs: Int = 2): Duration {
                shown =
                    MachineSamples.network.copy(
                        content = AreaContent.Network.of(NetworkDetail(Outcome.Success(all), Outcome.Success(Fixtures.addresses()))),
                    )
                waitForIdle()
                assertComposesOnScreenOnly("link-", all.size)
                return Budget.bestOf(runs = runs, between = {
                    shown = MachineSamples.network
                    waitForIdle()
                }) {
                    val content = AreaContent.Network.of(NetworkDetail(Outcome.Success(all), Outcome.Success(Fixtures.addresses())))
                    shown = MachineSamples.network.copy(content = content)
                    waitForIdle()
                    val list = onNodeWithTag(AreaTags.LIST)
                    val rows = minOf(all.size, AREA_ITEMS_SHOWN)
                    for (index in 0 until rows step rows / 20) list.performScrollToIndex(index)
                    if (more) list.performScrollToKey("link-more")
                    list.performScrollToKey("address:lo/::1/128")
                }
            }
            // one unmeasured pass on the small input, so the JIT's warm-up does not make the reference look slow
            measure(few, more = false, runs = 1)
            val reference = measure(few, more = false)
            val elapsed = measure(many, more = true)

            onNodeWithTag(AreaTags.address("::1/128")).assertIsDisplayed()
            onNodeWithTag(AreaTags.LIST).performScrollToKey("link-more")
            onNodeWithText("9500 more not shown", substring = true).assertIsDisplayed()
            Budget.assertScalesLikeReference("jumps through 10,000 links", reference, elapsed, maxRatio = 3.0)
        }
    }
}
