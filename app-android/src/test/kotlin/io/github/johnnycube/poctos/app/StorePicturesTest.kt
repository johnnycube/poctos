package io.github.johnnycube.poctos.app

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.feature.clusters.AddClusterTags
import io.github.johnnycube.poctos.feature.machines.MachineTags
import io.github.johnnycube.poctos.feature.machines.MembersTags
import io.github.johnnycube.poctos.feature.machines.WriteTags
import io.github.johnnycube.poctos.feature.shell.ShellTags
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.ui.write.TYPED_FIELD_TAG
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The pictures of a store listing: the whole app on its own demo cluster, in the sizes the stores ask for. They go to
 * `build/store-pictures`, and a person looks at each before it is copied into `fastlane` (branding/README.md, "Screenshots of
 * a store listing"). Nothing compares them with the ones there: what a screen looks like is fixed by the screenshot tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = DemoApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StorePicturesTest {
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

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    private fun draw(name: String, width: Int, height: Int) {
        val view = compose.activity.window.decorView
        assertEquals(width to height, view.width to view.height)
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        // Google Play takes screenshots without transparency only.
        picture.setHasAlpha(false)
        compose.runOnUiThread { view.draw(Canvas(picture)) }
        val file = File("build/store-pictures/$name.png").also { it.parentFile!!.mkdirs() }
        file.outputStream().use { assertTrue(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    private fun drawPhone(number: Int) = draw("phoneScreenshots/$number", 1080, 1920)

    private fun drawTablet(number: Int) = draw("tenInchScreenshots/$number", 2560, 1440)

    /** The clusters of the tests are nobody's to show: only the demo that everybody can add. */
    private fun unlockWithoutClusters() {
        compose.waitForIdle()
        compose.runOnUiThread { lock.unlock() }
        settle()
        for (cluster in DemoTalos.clusters) runBlocking { app.graph.clusterRepository.remove(cluster.id) }
        settle()
    }

    private fun openDemo() {
        tap(HomeTags.DEMO)
        compose.onNodeWithTag(ShellTags.DEMO_BAND).assertIsDisplayed()
        compose.onNodeWithTag(MembersTags.member(CONTROL_PLANE)).assertIsDisplayed()
    }

    private fun openLog() {
        tap(MachineTags.KERNEL_LOG)
        // The log shows its lines in batches, and builds what it shows on another thread.
        compose.waitUntil(timeoutMillis = 10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            compose.onAllNodesWithText("demo: eth0", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        settle()
    }

    private fun openSheet() {
        tap(WriteTags.OPEN_WINDOW)
        tap(WriteTags.action(MachineActionKind.REBOOT))
        compose.onNodeWithTag(TYPED_FIELD_TAG).performTextInput(IN_TROUBLE)
        settle()
        compose.onNodeWithText("Reboot $IN_TROUBLE").assertIsDisplayed()
    }

    // 432 dp by 768 dp at 2.5 pixels each: 1080 by 1920.
    @Test
    @Config(qualifiers = "w432dp-h768dp-port-notnight-400dpi")
    fun phone() {
        unlockWithoutClusters()
        tap(HomeTags.IMPORT)
        compose.onNodeWithTag(AddClusterTags.DEMO).assertExists()
        drawPhone(5)
        back()
        openDemo()
        drawPhone(1)
        tap(MembersTags.member(CONTROL_PLANE))
        compose.onNodeWithTag(MachineTags.ETCD).performScrollTo().assertIsDisplayed()
        settle()
        drawPhone(6)
        back()
        // Below the edge, and a lazy list has no row there.
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag(MembersTags.member(IN_TROUBLE)))
        tap(MembersTags.member(IN_TROUBLE))
        drawPhone(2)
        openLog()
        drawPhone(3)
        back()
        openSheet()
        drawPhone(4)
    }

    @Test
    @Config(qualifiers = "w432dp-h768dp-port-night-400dpi")
    fun phoneInTheDark() {
        unlockWithoutClusters()
        openDemo()
        drawPhone(7)
    }

    // 1280 dp by 720 dp at 2 pixels each: 2560 by 1440.
    @Test
    @Config(qualifiers = "w1280dp-h720dp-land-notnight-320dpi")
    fun tablet() {
        unlockWithoutClusters()
        openDemo()
        tap(MembersTags.member(IN_TROUBLE))
        drawTablet(1)
        openLog()
        drawTablet(2)
        back()
        openSheet()
        drawTablet(3)
        back()
        tap(MachineTags.area(MachineArea.NETWORK))
        drawTablet(4)
    }

    private companion object {
        const val CONTROL_PLANE = "demo-cp-1"
        const val IN_TROUBLE = "demo-worker-3"
    }
}
