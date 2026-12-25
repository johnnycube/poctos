package io.github.johnnycube.poctos.app

import android.Manifest
import android.app.Application
import android.os.Build
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import dev.zacsweers.metro.createGraphFactory
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.feature.machines.MachineTags
import io.github.johnnycube.poctos.feature.machines.MembersTags
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.feature.shell.settings.SettingsTags
import io.github.johnnycube.poctos.ui.context.ContextTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The setting Rows and keys through the whole app: chosen on its screen, seen in a log at once, and there for the next process. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = DemoApplication::class, qualifiers = "w411dp-h2600dp")
class RowsAndKeysTest {
    private val app = ApplicationProvider.getApplicationContext<DemoApplication>()

    init {
        shadowOf(app as Application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun settle() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    /** Opens the kernel's log from Home, and goes back there. */
    private fun heightsOfTheLogLines(): List<Dp> {
        tap(HomeTags.cluster(DemoTalos.homelab.name))
        tap(MembersTags.member(WORKER))
        tap(MachineTags.KERNEL_LOG)
        compose.waitUntil(timeoutMillis = 10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            compose.onAllNodes(LINE).fetchSemanticsNodes().isNotEmpty()
        }
        val lines = compose.onAllNodes(LINE)
        return lines.fetchSemanticsNodes().indices.map { lines[it].getUnclippedBoundsInRoot().height }.also { tap(ContextTags.HOME) }
    }

    @Test
    fun `large rows are chosen in the settings, apply at once and are kept`() {
        settle()
        compose.runOnUiThread { app.graph.appLock.unlock() }
        settle()
        assertTrue(heightsOfTheLogLines().any { it < 48.dp }, "compact until chosen otherwise")

        tap(HomeTags.SETTINGS)
        compose.onNodeWithTag(SettingsTags.rowSize(RowSize.COMPACT)).assertIsSelected()
        tap(SettingsTags.rowSize(RowSize.LARGE))
        compose.waitUntil(timeoutMillis = 10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            app.graph.observeAppSettings().value.rowSize == RowSize.LARGE
        }
        settle()
        compose.onNodeWithTag(SettingsTags.rowSize(RowSize.LARGE)).assertIsSelected()
        tap(SettingsTags.BACK)
        val heights = heightsOfTheLogLines()
        assertTrue(heights.all { it >= 48.dp }, "$heights")

        // The next process builds its graph anew.
        assertEquals(RowSize.LARGE, createGraphFactory<AppGraph.Factory>().create(app).observeAppSettings().value.rowSize)
    }

    private companion object {
        const val WORKER = "talos-worker-1"
        val LINE = SemanticsMatcher("a line of a log") {
            it.config.getOrNull(SemanticsProperties.TestTag).orEmpty().startsWith("log:")
        }
    }
}
