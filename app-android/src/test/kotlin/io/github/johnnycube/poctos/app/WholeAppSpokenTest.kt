package io.github.johnnycube.poctos.app

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.feature.clusters.AddClusterTags
import io.github.johnnycube.poctos.feature.logs.LogsTags
import io.github.johnnycube.poctos.feature.machines.MachineTags
import io.github.johnnycube.poctos.feature.machines.MembersTags
import io.github.johnnycube.poctos.feature.machines.WriteTags
import io.github.johnnycube.poctos.feature.shell.ShellTags
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.feature.shell.settings.SettingsTags
import io.github.johnnycube.poctos.ui.activity.ACTIVITY_BAR_TAG
import io.github.johnnycube.poctos.ui.context.ContextTags
import io.github.johnnycube.poctos.ui.spoken.ANNOUNCEMENT_TAG
import io.github.johnnycube.poctos.ui.write.TYPED_FIELD_TAG
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * The whole app as Android hands it to a screen reader: what the nodes say and where the focus goes while TalkBack's
 * exploration by touch is on. What TalkBack makes of it only a device shows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = DemoApplication::class, qualifiers = "w411dp-h2600dp")
// With real regions: Compose subtracts what lies in front from what is behind, and Robolectric's stand-in subtracts nothing.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WholeAppSpokenTest {
    private val app = ApplicationProvider.getApplicationContext<DemoApplication>()
    private val lock = app.graph.appLock

    init {
        shadowOf(app as Application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).run {
            // Compose sends its events only to a service that is there.
            setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
            setEnabled(true)
            setTouchExplorationEnabled(true)
        }
    }

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun settle() {
        compose.waitForIdle()
        // Longer than the wait until the reader knows the new controls.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun unlock() {
        compose.waitForIdle()
        compose.runOnUiThread { lock.unlock() }
        settle()
        assertTrue(lock.unlocked)
    }

    private fun shown(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private val composeView: View get() = views(compose.activity.window.decorView).first { it.accessibilityNodeProvider != null }

    private fun views(view: View): Sequence<View> =
        sequenceOf(view) + ((view as? ViewGroup)?.children?.flatMap(::views) ?: emptySequence())

    private fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }

    /** Null for what a screen reader cannot reach. */
    private fun infoOf(node: SemanticsNode): AccessibilityNodeInfo? =
        composeView.accessibilityNodeProvider.createAccessibilityNodeInfo(node.id)

    /** A double tap of TalkBack: it goes to the control, then presses it. */
    private fun doubleTap(tag: String) {
        readAt(tag)
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    private fun readAt(tag: String) {
        val id = compose.onNodeWithTag(tag).fetchSemanticsNode().id
        compose.runOnUiThread {
            composeView.accessibilityNodeProvider.performAction(id, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        }
        settle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    /** Everything that can be pressed has a name, its own or a text in it, and says it once; what opens a screen is no toggle. */
    private fun assertNamed(screen: String) {
        val nodes = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode().all().drop(1)
        val pressed = nodes.filter { infoOf(it)?.isClickable == true }
        assertTrue(pressed.isNotEmpty(), screen)
        val unnamed = pressed.filter { node ->
            // Of a control with controls or texts in it Compose hands the description on as a child of its own.
            node.all().none { part ->
                val texts = part.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                    part.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                texts.any(String::isNotBlank)
            }
        }
        assertEquals(emptyList(), unnamed.map { it.config.toString() }, "$screen: unnamed")
        val twice = pressed.map(::said).filter { said -> said.drop(1).any { said.first().contains(it, ignoreCase = true) } }
        assertEquals(emptyList(), twice, "$screen: said twice")
        val checkable = pressed.filter { infoOf(it)?.isCheckable == true }
            .map { it.config.getOrNull(SemanticsProperties.TestTag).orEmpty() }
        val opening = checkable.filter { tag -> listOf("member-", "service-", "machine-area", "machine-kernel").any(tag::startsWith) }
        assertEquals(emptyList(), opening, "$screen: rows that open are toggles")
    }

    @Test
    fun `everything that can be pressed has a name and says it once`() {
        unlock()
        assertNamed("Home")
        doubleTap(HomeTags.SETTINGS)
        assertTrue(shown(SettingsTags.SCREEN))
        assertNamed("the settings")
        back()
        doubleTap(HomeTags.MANAGE)
        assertNamed("Home while managing")
        doubleTap(HomeTags.MANAGE)
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        assertNamed("the machines")
        doubleTap(MembersTags.SORT)
        assertNamed("the sort sheet")
        back()
        doubleTap(MembersTags.member(WORKER))
        assertNamed("a machine")
        doubleTap(MachineTags.KERNEL_LOG)
        assertNamed("a log")
        back()
        doubleTap(WriteTags.OPEN_WINDOW)
        doubleTap(WriteTags.action(MachineActionKind.REBOOT))
        assertTrue(shown(WriteTags.SHEET))
        assertNamed("the sheet of a write")
    }

    /** What opens gets the focus, Back returns it, and a lock or a rotation keeps it where it was. */
    @Test
    fun `the focus follows the screens for a screen reader`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        compose.onNode(TITLE_WITH_FOCUS).assertExists()
        doubleTap(MembersTags.member(WORKER))
        compose.onNode(TITLE_WITH_FOCUS).assertExists()
        back()
        compose.onNodeWithTag(MembersTags.member(WORKER)).assertIsFocused()
        compose.runOnUiThread { lock.lockNow() }
        settle()
        unlock()
        compose.onNodeWithTag(MembersTags.member(WORKER)).assertIsFocused()
        // It begins at the first text and is brought to the row. Then it goes on, which gives a control no focus of Compose's.
        readAt(MembersTags.AUTO_REFRESH)
        readAt(MembersTags.SORT)
        compose.activityRule.scenario.recreate()
        settle()
        compose.onNodeWithTag(MembersTags.SORT).assertIsFocused()
        back()
        compose.onNodeWithTag(HomeTags.cluster(DemoTalos.homelab.name)).assertIsFocused()
    }

    private val readerIsOn: String? get() =
        composeView.accessibilityNodeProvider.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)?.viewIdResourceName

    /** The sentence about a slow refresh comes with the progress bar: under it, it would be covered, and not be there to read. */
    @Test
    fun `a screen reader can read that a refresh takes longer`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        app.graph.homelab.latency = 5.seconds
        doubleTap(MembersTags.REFRESH)
        compose.onNodeWithTag(ACTIVITY_BAR_TAG).assertExists()
        val sentence = compose.onNodeWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNode()
        assertEquals("Refreshing the machines", infoOf(sentence)?.contentDescription)
    }

    /** It went back to the control before the app asked: then nothing is due, and the next swipe is the user's. */
    @Test
    fun `a screen reader that is there already is not brought back later`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        doubleTap(MembersTags.SORT)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(100)
        val sort = compose.onNodeWithTag(MembersTags.SORT).fetchSemanticsNode().id
        compose.runOnUiThread {
            composeView.accessibilityNodeProvider.performAction(sort, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        }
        compose.mainClock.autoAdvance = true
        settle()
        assertEquals(MembersTags.SORT, readerIsOn)
        compose.onNodeWithTag(MembersTags.SORT).assertIsFocused()
        readAt(MembersTags.AUTO_REFRESH)
        assertEquals(MembersTags.AUTO_REFRESH, readerIsOn)
    }

    /** The time stands still only while the screen reader is on it. */
    @Test
    fun `the time of the write window goes on when the screen reader lets go of it`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        doubleTap(MembersTags.member(WORKER))
        doubleTap(WriteTags.OPEN_WINDOW)
        fun time(): String {
            app.graph.marks += 10.seconds
            repeat(3) { settle() }
            return compose.onNodeWithTag(WriteTags.WINDOW_LEFT).fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        }
        // The first step is brought to Close window, which has the focus now.
        repeat(2) { readAt(WriteTags.WINDOW_LEFT) }
        val held = time()
        assertEquals(held, time())
        val id = compose.onNodeWithTag(WriteTags.WINDOW_LEFT).fetchSemanticsNode().id
        compose.runOnUiThread {
            composeView.accessibilityNodeProvider.performAction(id, AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null)
        }
        assertNotEquals(held, time())
    }

    /** In a new window TalkBack takes no notice of the focus and begins at the first text by itself. */
    @Test
    fun `a turn keeps the screen reader where it was`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        readAt(MembersTags.member(WORKER))
        compose.activityRule.scenario.recreate()
        settle()
        readAt(MembersTags.AUTO_REFRESH)
        assertEquals(MembersTags.member(WORKER), readerIsOn)
        // Once: the user goes on from there.
        readAt(MembersTags.AUTO_REFRESH)
        assertEquals(MembersTags.AUTO_REFRESH, readerIsOn)
    }

    /** Behind the prompt the window stood back, and TalkBack begins in it as in a new one. */
    @Test
    fun `an unlock keeps the screen reader where it was`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        readAt(MembersTags.member(WORKER))
        compose.runOnUiThread { lock.lockNow() }
        settle()
        unlock()
        readAt(MembersTags.AUTO_REFRESH)
        assertEquals(MembersTags.member(WORKER), readerIsOn)
    }

    /** Held sideways the list shows two machines, and draws no others: the row has to be scrolled to first. */
    private fun turnedWithTheRowBelowTheEdge(inTouch: Boolean) {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        InstrumentationRegistry.getInstrumentation().setInTouchMode(inTouch)
        settle()
        readAt(MembersTags.member(WORKER))
        RuntimeEnvironment.setQualifiers("w915dp-h411dp-land")
        compose.activityRule.scenario.recreate()
        settle()
        compose.onNodeWithTag(MembersTags.member(WORKER)).assertIsDisplayed().assertIsFocused()
        // Back upright, and from there to where the reader was.
        RuntimeEnvironment.setQualifiers("w411dp-h2600dp-port")
        compose.activityRule.scenario.recreate()
        settle()
        compose.onNodeWithTag(MembersTags.member(WORKER)).assertIsDisplayed().assertIsFocused()
    }

    @Test
    fun `a turn brings a row below the edge back with the focus`() = turnedWithTheRowBelowTheEdge(inTouch = true)

    @Test
    fun `a turn brings a row below the edge back in keyboard mode`() = turnedWithTheRowBelowTheEdge(inTouch = false)

    /** After the sheet of a write the focus is on the window's button, not on the write it came from. */
    @Test
    fun `a screen reader is never brought to a write`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        doubleTap(MembersTags.member(WORKER))
        doubleTap(WriteTags.OPEN_WINDOW)
        compose.onNodeWithTag(WriteTags.CLOSE_WINDOW).assertIsFocused()
        doubleTap(WriteTags.action(MachineActionKind.REBOOT))
        back()
        assertFalse(shown(WriteTags.SHEET))
        compose.onNodeWithTag(WriteTags.CLOSE_WINDOW).assertIsFocused()
    }

    /** A line the reader is on holds the followed log still. */
    @Test
    fun `a line being read pauses the log`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        doubleTap(MembersTags.member(WORKER))
        doubleTap(MachineTags.KERNEL_LOG)
        compose.waitUntil(timeoutMillis = 10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            compose.onAllNodes(LOG_LINE).fetchSemanticsNodes().isNotEmpty()
        }
        fun following() = compose.onNodeWithTag(LogsTags.FOLLOW).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected)
        assertEquals(true, following())
        readAt(compose.onAllNodes(LOG_LINE).fetchSemanticsNodes().last().config[SemanticsProperties.TestTag])
        assertEquals(false, following())
    }

    /**
     * After a typed PIN the window is in keyboard mode: there Compose sends, after every scroll, that the screen reader
     * went to the control that has the focus. The reader lost its place at each new line.
     */
    @Test
    fun `a followed log leaves the screen reader where it is`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        doubleTap(MembersTags.member(WORKER))
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.activityRule.scenario.recreate()
        settle()
        doubleTap(MachineTags.KERNEL_LOG)
        assertFalse(composeView.isInTouchMode)
        compose.onNodeWithTag(LogsTags.TITLE).assertIsFocused()
        readAt(LogsTags.WRAP)
        val stream = app.graph.homelab.logStreams.last()
        // More than the window holds at once, then line by line.
        repeat(FULL_WINDOW + NEW_LINES) {
            assertTrue(stream.events.trySend(LogEvent.Line(LogLine("line $it."))).isSuccess)
            if (it >= FULL_WINDOW) {
                compose.waitUntil(timeoutMillis = 10_000) {
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
                    compose.onAllNodesWithText("line $it.", substring = true).fetchSemanticsNodes().isNotEmpty()
                }
                settle()
            }
        }
        compose.onNodeWithText("line 0.", substring = true).assertDoesNotExist()
        assertEquals(LogsTags.WRAP, readerIsOn)
    }

    /** The lines go five seconds after the screen did; what they are filtered by stays, and the field must show it. */
    @Test
    fun `after a lock the filter's field shows what the log is filtered by`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        doubleTap(MembersTags.member(WORKER))
        doubleTap(MachineTags.KERNEL_LOG)
        compose.onNodeWithTag(LogsTags.FILTER).performTextInput("eth")
        settle()
        compose.runOnUiThread { lock.lockNow() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        settle()
        unlock()
        val field = compose.onNodeWithTag(LogsTags.FILTER).fetchSemanticsNode().config
        assertEquals("eth", field.getOrNull(SemanticsProperties.EditableText)?.text)
    }

    /** Compose starts the input of a field after it has the focus, and opens the keyboard with it. */
    @Test
    fun `after a lock the keyboard is open only where it was`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        doubleTap(MembersTags.member(WORKER))
        doubleTap(MachineTags.KERNEL_LOG)
        // A PIN is typed, which counts as a keyboard.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.onNodeWithTag(LogsTags.FILTER).performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        val manager = app.getSystemService(InputMethodManager::class.java)
        val keyboard = shadowOf(manager)
        assertTrue(keyboard.isSoftInputVisible)
        compose.runOnUiThread { manager.hideSoftInputFromWindow(composeView.windowToken, 0) }
        settle()
        assertFalse(keyboard.isSoftInputVisible)
        compose.runOnUiThread { lock.lockNow() }
        settle()
        unlock()
        compose.onNodeWithTag(LogsTags.FILTER).assertIsFocused()
        assertFalse(keyboard.isSoftInputVisible)
    }

    /** Android reads a field's description in place of its text, so the name of the filter must not be one of the field. */
    @Test
    fun `the filter says its name and what is typed`() {
        unlock()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        doubleTap(MembersTags.member(WORKER))
        doubleTap(MachineTags.KERNEL_LOG)
        compose.onNodeWithTag(LogsTags.FILTER).performTextInput("eth")
        settle()
        val node = compose.onNodeWithTag(LogsTags.FILTER, useUnmergedTree = true).fetchSemanticsNode()
        val field = infoOf(node)!!
        assertEquals("eth", field.text?.toString())
        assertNull(field.contentDescription)
        val inside = node.all().mapNotNull { infoOf(it)?.contentDescription?.toString() }
        assertTrue("Filter lines" in inside, "$inside")
    }

    @Test
    fun `a context says whether it is ticked`() {
        unlock()
        doubleTap(ContextTags.ADD)
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", "context: lab"))
        doubleTap(AddClusterTags.PASTE)
        val contexts = compose.onAllNodes(CONTEXT).fetchSemanticsNodes()
        assertTrue(contexts.isNotEmpty())
        contexts.forEach { assertTrue(infoOf(it)!!.isCheckable, "${it.config}") }
    }

    /** What a screen reader can reach: the nodes Android gets, without those that something in front covers whole. */
    private fun reached(): Set<String> = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode().all()
        .filter { infoOf(it) != null }
        .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }
        .toSet()

    /** Nothing under a sheet or a question can be read or pressed: above all not the writes under the sheet of a write. */
    @Test
    fun `what lies under a sheet is out of reach`() {
        unlock()
        doubleTap(HomeTags.MANAGE)
        val manage = reached()
        doubleTap(HomeTags.remove(DemoTalos.homelab.name))
        assertTrue(HomeTags.CONFIRM_REMOVAL in reached())
        assertEquals(emptySet(), manage.filter { it.startsWith("home-") }.toSet() intersect reached(), "under the question")
        back()
        doubleTap(HomeTags.MANAGE)
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        doubleTap(MembersTags.member(WORKER))
        doubleTap(WriteTags.OPEN_WINDOW)
        val controls = setOf(
            MachineTags.REFRESH,
            MachineTags.KERNEL_LOG,
            WriteTags.CLOSE_WINDOW,
            WriteTags.action(MachineActionKind.REBOOT),
            WriteTags.action(MachineActionKind.SHUTDOWN),
        )
        assertEquals(controls, controls intersect reached())
        val chrome = setOf(ContextTags.HOME, ContextTags.CLUSTER)
        assertEquals(chrome, chrome intersect reached())
        doubleTap(WriteTags.action(MachineActionKind.REBOOT))
        assertTrue(WriteTags.SHEET in reached())
        assertEquals(emptySet(), controls intersect reached(), "under the sheet")
        assertEquals(emptySet(), chrome intersect reached(), "below the sheet")
    }

    /** From Add cluster into the demo and up to a write: it says that it is the demo in every place, and nothing of it interrupts. */
    @Test
    fun `the demo says what it is on every screen`() {
        fun texts(): List<String> = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode().all().filter { infoOf(it) != null }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        val band = "Demo: made-up machines. Nothing is sent."
        unlock()
        doubleTap(ContextTags.ADD)
        assertNamed("Add cluster")
        doubleTap(AddClusterTags.DEMO)
        settle()
        assertTrue(shown(MembersTags.member("demo-cp-1")))
        assertNamed("the demo's machines")
        assertEquals(1, texts().count { it == band })
        val chip = compose.onNodeWithTag(ContextTags.CLUSTER).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertTrue(chip.startsWith("Demo cluster demo, "), chip)
        compose.onNodeWithTag(ShellTags.DEMO_BAND).assertExists()
        assertNull(compose.onNodeWithText(band).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion))
        doubleTap(MembersTags.member("demo-worker-1"))
        settle()
        doubleTap(WriteTags.OPEN_WINDOW)
        doubleTap(WriteTags.action(MachineActionKind.REBOOT))
        settle()
        assertTrue("This is the demo. No machine is touched." in texts())
        assertTrue(band !in texts(), "the band is silent under the sheet")
        compose.onNodeWithTag(TYPED_FIELD_TAG).performTextInput("demo-worker-1")
        settle()
        compose.onNodeWithText("Reboot demo-worker-1").performSemanticsAction(SemanticsActions.OnClick)
        repeat(3) { settle() }
        assertTrue("This is the demo. No machine is touched." in texts())
        assertTrue("Reboot of demo-worker-1 started." in texts(), "${texts()}")
    }

    /** The nodes in the order Android gets for a screen reader, from the band or the title to the dock: each names the next one. */
    private fun readInOrder(): List<SemanticsNode> {
        val provider = composeView.accessibilityNodeProvider
        val nodes = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode().all().associateBy { it.id }
        val next = nodes.keys.mapNotNull { id ->
            val info = provider.createAccessibilityNodeInfo(id) ?: return@mapNotNull null
            provider.addExtraDataToAccessibilityNodeInfo(id, info, TRAVERSAL_BEFORE, Bundle())
            info.extras.getInt(TRAVERSAL_BEFORE, -1).takeIf { it >= 0 }?.let { id to it }
        }.toMap()
        val first = (next.keys - next.values.toSet()).single()
        return generateSequence(first) { next[it] }.mapNotNull(nodes::get).toList()
    }

    /**
     * What TalkBack has to say at the stop [node]: its own words, then those of the parts that are no stop of their own. Read from
     * Android's tree, as Compose hands the description of a control with texts in it on as a child that its own tree does not show.
     */
    private fun said(node: SemanticsNode): List<String> {
        fun inside(id: Int): List<AccessibilityNodeInfo> {
            val info = composeView.accessibilityNodeProvider.createAccessibilityNodeInfo(id) ?: return emptyList()
            if (id != node.id && (info.isClickable || info.isScreenReaderFocusable)) return emptyList()
            return listOf(info) + (0 until info.childCount).flatMap { inside(childId(info, it)) }
        }
        return inside(node.id).mapNotNull { (it.contentDescription ?: it.text)?.toString() }.filter { it.isNotBlank() }
    }

    /** Compose's id of a child, which Android keeps in the upper half of its own. */
    private fun childId(info: AccessibilityNodeInfo, index: Int): Int =
        (
            ReflectionHelpers.callInstanceMethod<Long>(
                info,
                "getChildId",
                ReflectionHelpers.ClassParameter.from(Int::class.java, index),
            ) shr
                32
            )
            .toInt()

    private fun saidInOrder(): List<String> = readInOrder().flatMap(::said).distinct()

    private fun addDemo() {
        doubleTap(ContextTags.ADD)
        doubleTap(AddClusterTags.DEMO)
        settle()
        assertTrue(shown(MembersTags.member("demo-worker-3")))
    }

    private fun assertBandIsReadFirst(vararg after: String) {
        val said = saidInOrder()
        assertEquals(DEMO_BAND, said.first(), "$said")
        assertEquals(1, readInOrder().count { node -> DEMO_BAND in said(node) })
        val places = after.map { words -> said.indexOf(words).also { assertTrue(it > 0, "$words: $said") } }
        assertEquals(places.sorted(), places, "$said")
    }

    /** What the screens show is made up: who reads them from the top hears that before the first machine. */
    @Test
    fun `the band of the demo is read before the screen below it`() {
        unlock()
        addDemo()
        // The dock comes after the content, as everywhere.
        assertBandIsReadFirst("Machines", "Home")
        doubleTap(MembersTags.member("demo-worker-1"))
        settle()
        assertBandIsReadFirst("demo-worker-1", "Home")
        // The screen begins at its title all the same: the band takes no focus and interrupts nothing.
        compose.onNode(TITLE_WITH_FOCUS).assertExists()
    }

    @Test
    @Config(qualifiers = "w1280dp-h900dp-land")
    fun `the band of the demo is read before both panes`() {
        unlock()
        addDemo()
        doubleTap(MembersTags.member("demo-worker-1"))
        settle()
        assertBandIsReadFirst("Machines", "demo-worker-1")
    }

    @Test
    fun `a screen without the band begins at its title`() {
        unlock()
        addDemo()
        back()
        if (!shown(HomeTags.cluster("demo"))) back()
        assertEquals("Clusters", saidInOrder().first())
        assertTrue(DEMO_BAND !in saidInOrder())
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        assertEquals("Machines", saidInOrder().first())
        doubleTap(MembersTags.member(WORKER))
        assertEquals(WORKER, saidInOrder().first())
    }

    private fun assertEachMachineIsSaidOnce() {
        val rows = compose.onAllNodes(tagged("member-"), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(rows.size >= 3)
        for (row in rows) {
            val said = said(row)
            assertEquals(1, said.size, "$said")
            assertTrue(said.single().count { it == ',' } >= 3, "the whole sentence: $said")
        }
    }

    @Test
    fun `each machine is one stop with one sentence`() {
        unlock()
        addDemo()
        assertEachMachineIsSaidOnce()
        back()
        if (!shown(HomeTags.cluster("demo"))) back()
        doubleTap(HomeTags.cluster(DemoTalos.homelab.name))
        assertEachMachineIsSaidOnce()
    }

    @Test
    @Config(qualifiers = "w1280dp-h900dp-land")
    fun `each machine of the table is one stop with one sentence`() {
        unlock()
        addDemo()
        assertEachMachineIsSaidOnce()
    }

    /** Nothing of the app listens any more once the screen reader is off. */
    @Test
    fun `the listener goes with the screen reader`() {
        unlock()
        val parent = composeView.parent as ViewGroup
        assertNotNull(parent.accessibilityDelegate)
        compose.runOnUiThread { shadowOf(app.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(false) }
        settle()
        assertNull(parent.accessibilityDelegate)
    }

    private companion object {
        const val WORKER = "talos-worker-1"
        const val DEMO_BAND = "Demo: made-up machines. Nothing is sent."

        /** What Compose answers a test that asks which node comes after one, as it tells the services. */
        const val TRAVERSAL_BEFORE = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
        const val FULL_WINDOW = 300
        const val NEW_LINES = 5
        val LOG_LINE = tagged("log:")
        val CONTEXT = tagged("add-context-")
        val TITLE_WITH_FOCUS = SemanticsMatcher("a heading with the focus") {
            it.config.getOrNull(SemanticsProperties.Heading) != null && it.config.getOrNull(SemanticsProperties.Focused) == true
        }

        fun tagged(prefix: String) = SemanticsMatcher("tagged $prefix") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
        }
    }
}
