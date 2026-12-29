package io.github.johnnycube.poctos.app

import android.Manifest
import android.app.Application
import android.graphics.Insets
import android.os.Build
import android.os.Looper
import android.view.WindowInsets
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.feature.clusters.AddClusterTags
import io.github.johnnycube.poctos.feature.logs.FOLLOW_PILL_TAG
import io.github.johnnycube.poctos.feature.logs.LOG_LIST_TAG
import io.github.johnnycube.poctos.feature.machines.MachineTags
import io.github.johnnycube.poctos.feature.machines.MembersTags
import io.github.johnnycube.poctos.feature.machines.WriteTags
import io.github.johnnycube.poctos.ui.context.ContextTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The whole app with a taskbar or a bar of three buttons at the bottom of its window: what stands last on a screen can be read and
 * pressed above it, with the rail of a tablet and with the dock. A pixel is a dp here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = DemoApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboveTaskbarTest {
    private val app = ApplicationProvider.getApplicationContext<DemoApplication>()
    private val lock = app.graph.appLock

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

    private fun openMachine() {
        compose.waitForIdle()
        compose.runOnUiThread {
            lock.unlock()
            // Android tells the window its insets again and again, so the bar is put into them each time.
            compose.activity.window.decorView.run {
                setOnApplyWindowInsetsListener { view, insets ->
                    val bar = Insets.of(0, 0, 0, BAR)
                    view.onApplyWindowInsets(WindowInsets.Builder(insets).setInsets(WindowInsets.Type.navigationBars(), bar).build())
                }
                requestApplyInsets()
            }
        }
        settle()
        // The dock and the rail stand above the bar, so the app knows of it: without it their button would end lower.
        check("Add cluster", compose.onNodeWithTag(ContextTags.ADD))
        assertNothingCovered()
        tap(ContextTags.ADD)
        tap(AddClusterTags.DEMO)
        settle()
        tap(MembersTags.member("demo-cp-1"))
        settle()
    }

    private val covered = mutableMapOf<String, Float>()

    /** Keeps [name] if the bar covers a part of it. */
    private fun check(name: String, node: SemanticsNodeInteraction) {
        settle()
        node.assertIsDisplayed()
        val bottom = node.fetchSemanticsNode().run { positionInRoot.y + size.height }
        if (bottom > compose.activity.window.decorView.height - BAR) covered[name] = bottom
    }

    private fun assertNothingCovered() = assertEquals(emptyMap(), covered, "lower edges below the upper edge of the bar")

    private fun lastEntries() {
        openMachine()
        compose.onNodeWithTag(MembersTags.LIST).performScrollToNode(hasTestTag(MembersTags.member("demo-worker-3")))
        check("the last machine", compose.onNodeWithTag(MembersTags.member("demo-worker-3")))
        for (kind in listOf(MachineActionKind.REBOOT, MachineActionKind.SHUTDOWN)) {
            check("$kind", compose.onNodeWithTag(WriteTags.action(kind)).performScrollTo())
        }
        check("the etcd members", compose.onNodeWithTag(MachineTags.ETCD).performScrollTo())
        assertNothingCovered()
    }

    private fun log() {
        openMachine()
        tap(MachineTags.serviceLog("kubelet"))
        // The log shows its lines in batches, and builds what it shows on another thread.
        compose.waitUntil(timeoutMillis = 10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            compose.onAllNodesWithText("[demo]", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        check("the newest line", compose.onAllNodesWithText("[demo]", substring = true).onLast())
        assertTrue(compose.onAllNodesWithTag(FOLLOW_PILL_TAG).fetchSemanticsNodes().isEmpty(), "the log follows")
        compose.onNodeWithTag(LOG_LIST_TAG).performTouchInput { swipeDown() }
        check("the pill", compose.onNodeWithTag(FOLLOW_PILL_TAG))
        assertNothingCovered()
    }

    private fun sheet() {
        openMachine()
        tap(WriteTags.OPEN_WINDOW)
        tap(WriteTags.action(MachineActionKind.REBOOT))
        check("the sheet", compose.onNodeWithTag(WriteTags.SHEET))
        for (answer in listOf("Keep running", "Reboot demo-cp-1")) check(answer, compose.onNodeWithText(answer).performScrollTo())
        assertNothingCovered()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `the last entries stand above the bar beside the rail`() = lastEntries()

    @Test
    @Config(qualifiers = FOLDABLE)
    fun `the last entries stand above the bar with the dock`() = lastEntries()

    @Test
    @Config(qualifiers = TABLET)
    fun `the end of a log and its pill stand above the bar beside the rail`() = log()

    @Test
    @Config(qualifiers = FOLDABLE)
    fun `the end of a log and its pill stand above the bar with the dock`() = log()

    @Test
    @Config(qualifiers = TABLET, fontScale = LARGE_FONT)
    fun `the answers of a tall sheet stand above the bar beside the rail`() = sheet()

    @Test
    @Config(qualifiers = FOLDABLE, fontScale = LARGE_FONT)
    fun `the answers of a tall sheet stand above the bar with the dock`() = sheet()

    private companion object {
        const val BAR = 56
        const val TABLET = "w1280dp-h800dp-land-mdpi"
        const val FOLDABLE = "w720dp-h960dp-port-mdpi"
        const val LARGE_FONT = 1.8f
    }
}
