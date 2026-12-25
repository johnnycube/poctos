package io.github.johnnycube.poctos.app

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.test.core.app.ApplicationProvider
import dev.zacsweers.metro.createGraphFactory
import io.github.johnnycube.poctos.app.lock.AppLock
import io.github.johnnycube.poctos.data.demo.DemoActionLog
import io.github.johnnycube.poctos.data.demo.DemoClusterRow
import io.github.johnnycube.poctos.data.demo.DemoSessionFactory
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.LocalDatabase
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeCertificateDates
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSession
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessionFactory
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeListSortStore
import io.github.johnnycube.poctos.domain.testing.FakeLocalDatabase
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.FakePock8sApp
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.FakeTalosconfigReader
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.bridge.CheckPock8s
import io.github.johnnycube.poctos.domain.usecase.bridge.OpenInPock8s
import io.github.johnnycube.poctos.domain.usecase.cluster.AcknowledgeClusterListLoss
import io.github.johnnycube.poctos.domain.usecase.cluster.AddDemoCluster
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckCertificates
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import io.github.johnnycube.poctos.domain.usecase.cluster.ImportClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.LoadCertificateNotices
import io.github.johnnycube.poctos.domain.usecase.cluster.LoadUnusableEntries
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusterListLoss
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveVaultState
import io.github.johnnycube.poctos.domain.usecase.cluster.PreviewTalosconfig
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster
import io.github.johnnycube.poctos.domain.usecase.cluster.RequestLocalNetworkAccess
import io.github.johnnycube.poctos.domain.usecase.list.LoadListSort
import io.github.johnnycube.poctos.domain.usecase.list.SaveListSort
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.MayStartOver
import io.github.johnnycube.poctos.domain.usecase.lock.ResetApp
import io.github.johnnycube.poctos.domain.usecase.lock.UnlockApp
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.logs.FollowLog
import io.github.johnnycube.poctos.domain.usecase.machine.FindKubernetesApi
import io.github.johnnycube.poctos.domain.usecase.machine.LoadDisks
import io.github.johnnycube.poctos.domain.usecase.machine.LoadEtcdMembers
import io.github.johnnycube.poctos.domain.usecase.machine.LoadEtcdStatus
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachine
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachineStatus
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMembers
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMounts
import io.github.johnnycube.poctos.domain.usecase.machine.LoadNetwork
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads
import io.github.johnnycube.poctos.domain.usecase.write.CloseWriteWindow
import io.github.johnnycube.poctos.domain.usecase.write.FollowMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.ObserveLastWrite
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteAccess
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteHold
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteWindows
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.RequestWriteWindow
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.feature.clusters.AddClusterTags
import io.github.johnnycube.poctos.feature.logs.LINE_SHEET_TAG
import io.github.johnnycube.poctos.feature.logs.LogsTags
import io.github.johnnycube.poctos.feature.logs.LogsUseCases
import io.github.johnnycube.poctos.feature.machines.MachineTags
import io.github.johnnycube.poctos.feature.machines.MachineUseCases
import io.github.johnnycube.poctos.feature.machines.MachineWritesUseCases
import io.github.johnnycube.poctos.feature.machines.MemberColumn
import io.github.johnnycube.poctos.feature.machines.MembersTags
import io.github.johnnycube.poctos.feature.machines.WriteTags
import io.github.johnnycube.poctos.feature.shell.ShellUseCases
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.feature.shell.lock.LockTags
import io.github.johnnycube.poctos.ui.context.ContextTags
import io.github.johnnycube.poctos.ui.write.TYPED_FIELD_TAG
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowViewRootImpl
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.time.TestTimeSource

/**
 * The whole app behind its lock, on the clusters of the tests (`DemoTalos`): what Esc and Back do to everything that opens over a screen, how the
 * view of a write can be closed, and what is left of the keys once the app locked. The pieces have tests of their own;
 * here it is the app's wiring of them.
 */
@RunWith(RobolectricTestRunner::class)
// Tall, so that every row of a lazy list is there.
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = DemoApplication::class, qualifiers = "w411dp-h2600dp")
class WholeAppKeysTest {
    private val app = ApplicationProvider.getApplicationContext<DemoApplication>()
    private val demo = app.graph
    private val lock = demo.appLock

    init {
        shadowOf(app as Application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun unlock() {
        compose.waitForIdle()
        compose.runOnUiThread { lock.unlock() }
        settle()
        assertTrue(lock.unlocked)
    }

    private fun settle() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun send(code: Int, action: Int, meta: Int = 0, flags: Int = 0) =
        compose.activity.dispatchKeyEvent(KeyEvent(0, 0, action, code, 0, meta, 0, 0, flags))

    private fun press(code: Int, meta: Int = 0) {
        compose.runOnUiThread {
            send(code, KeyEvent.ACTION_DOWN, meta)
            send(code, KeyEvent.ACTION_UP, meta)
        }
        settle()
    }

    private fun esc() = press(KeyEvent.KEYCODE_ESCAPE)

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    private fun shown(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun openMembers() {
        unlock()
        tap(HomeTags.cluster(DemoTalos.homelab.name))
        assertTrue(shown(MembersTags.member(WORKER)))
    }

    private fun openMachine() {
        openMembers()
        tap(MembersTags.member(WORKER))
        assertTrue(shown(WriteTags.OPEN_WINDOW))
    }

    private fun openSheet(kind: MachineActionKind = MachineActionKind.SHUTDOWN) {
        openMachine()
        tap(WriteTags.OPEN_WINDOW)
        tap(WriteTags.action(kind))
        assertTrue(shown(TYPED_FIELD_TAG))
    }

    private fun sendShutdown() {
        openSheet()
        compose.onNodeWithTag(TYPED_FIELD_TAG).performTextInput(WORKER)
        settle()
        compose.onNodeWithText("Shut down $WORKER").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertEquals(1, sent())
    }

    private fun sent() = demo.homelab.writes.sent.size

    private fun overview(): List<String> {
        val groups = mutableListOf<KeyboardShortcutGroup>()
        compose.activity.onProvideKeyboardShortcuts(groups, null, 0)
        return groups.flatMap { it.items }.map { it.label.toString() }
    }

    /** Back, as Esc, closes what is open over the screen, and the screen stays. */
    @Test
    fun `back and Esc close the sort sheet and not the list`() {
        openMembers()
        for (close in listOf(::back, ::esc)) {
            tap(MembersTags.SORT)
            assertTrue(shown(MembersTags.sortChoice(MemberColumn.ROLE)))
            close()
            assertFalse(shown(MembersTags.sortChoice(MemberColumn.ROLE)))
            assertTrue(shown(MembersTags.SORT))
        }
        back()
        assertTrue(shown(HomeTags.cluster(DemoTalos.homelab.name)))
    }

    @Test
    fun `back and Esc close a log line and not the log`() {
        openMachine()
        tap(MachineTags.KERNEL_LOG)
        // The log shows its lines in batches, and builds what it shows on another thread.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(LOG_LINE).fetchSemanticsNodes().isNotEmpty() }
        for (close in listOf(::back, ::esc)) {
            compose.onAllNodes(LOG_LINE).onFirst().performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(timeoutMillis = 10_000) { shown(LINE_SHEET_TAG) }
            close()
            compose.waitUntil(timeoutMillis = 10_000) { !shown(LINE_SHEET_TAG) }
            assertTrue(shown(LogsTags.FILTER))
        }
    }

    @Test
    fun `back and Esc close the sheet of a write and send nothing`() {
        openSheet()
        for (close in listOf(::back, ::esc)) {
            if (!shown(WriteTags.SHEET)) tap(WriteTags.action(MachineActionKind.SHUTDOWN))
            assertTrue(shown(WriteTags.SHEET))
            close()
            assertFalse(shown(WriteTags.SHEET))
            assertTrue(shown(WriteTags.CLOSE_WINDOW))
        }
        assertEquals(0, sent())
    }

    /** In the import Back goes back one step, as before there were keys. */
    @Test
    fun `back and Esc go back one step in the import`() {
        unlock()
        tap(ContextTags.ADD)
        for (close in listOf(::back, ::esc)) {
            app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", "context: lab"))
            tap(AddClusterTags.PASTE)
            assertTrue(shown(AddClusterTags.REVIEW))
            close()
            assertFalse(shown(AddClusterTags.REVIEW))
            assertTrue(shown(AddClusterTags.PASTE))
        }
        back()
        assertFalse(shown(AddClusterTags.PASTE))
    }

    /** With a keyboard alone: from an empty Home into the demo and back, and the focus is never lost. */
    @Test
    fun `the demo is added and removed from an empty Home`() {
        unlock()
        for (cluster in DemoTalos.clusters) runBlocking { demo.clusterRepository.remove(cluster.id) }
        settle()
        tabTo(HomeTags.DEMO)
        press(KeyEvent.KEYCODE_ENTER)
        theDemoOpensOnItsTitle()
        esc()
        assertTrue(shown(HomeTags.cluster("demo")))
        assertFalse(shown(HomeTags.DEMO))
        // The button that Home was left by is gone, so the title has the focus, and the next step goes into the screen.
        assertEquals(listOf("Clusters"), focusedTexts())
        press(KeyEvent.KEYCODE_TAB)
        assertTrue(focused(HomeTags.MANAGE))
        focusOn(HomeTags.MANAGE)
        press(KeyEvent.KEYCODE_ENTER)
        focusOn(HomeTags.remove("demo"))
        press(KeyEvent.KEYCODE_ENTER)
        focusOn(HomeTags.CONFIRM_REMOVAL)
        press(KeyEvent.KEYCODE_ENTER)
        assertTrue(shown(HomeTags.DEMO))
        assertTrue(focused(HomeTags.IMPORT), "the empty Home has the focus")
    }

    /** The demo keeps its id: added again it must not find the write window of its last visit open. */
    @Test
    fun `the write window of the demo goes with it`() {
        unlock()
        tap(ContextTags.ADD)
        tap(AddClusterTags.DEMO)
        waitForTheDemo { shown(MembersTags.member("demo-worker-1")) }
        tap(MembersTags.member("demo-worker-1"))
        waitForTheDemo { shown(WriteTags.OPEN_WINDOW) }
        tap(WriteTags.OPEN_WINDOW)
        assertTrue(shown(WriteTags.CLOSE_WINDOW))
        while (!shown(HomeTags.MANAGE)) back()
        tap(HomeTags.MANAGE)
        tap(HomeTags.remove("demo"))
        tap(HomeTags.CONFIRM_REMOVAL)
        waitForTheDemo { !shown(HomeTags.cluster("demo")) }
        tap(HomeTags.MANAGE)
        tap(ContextTags.ADD)
        tap(AddClusterTags.DEMO)
        waitForTheDemo { shown(MembersTags.member("demo-worker-1")) }
        tap(MembersTags.member("demo-worker-1"))
        waitForTheDemo { shown(WriteTags.OPEN_WINDOW) || shown(WriteTags.CLOSE_WINDOW) }
        assertTrue(shown(WriteTags.OPEN_WINDOW), "the window has to be opened anew")
    }

    /** The other way in, for who has clusters already: Esc goes to Home, where the way to Add cluster still is. */
    @Test
    fun `the demo is added from Add cluster with a keyboard alone`() {
        unlock()
        tabTo(ContextTags.ADD)
        press(KeyEvent.KEYCODE_ENTER)
        tabTo(AddClusterTags.DEMO)
        press(KeyEvent.KEYCODE_ENTER)
        theDemoOpensOnItsTitle()
        esc()
        assertTrue(shown(HomeTags.cluster("demo")))
        assertTrue(focused(ContextTags.ADD))
    }

    private fun tabTo(tag: String) {
        var tabs = 0
        while (!focused(tag) && tabs++ < 30) press(KeyEvent.KEYCODE_TAB)
        assertTrue(focused(tag), tag)
    }

    private fun theDemoOpensOnItsTitle() {
        waitForTheDemo { shown(MembersTags.member("demo-worker-3")) }
        assertEquals(listOf("Machines"), focusedTexts())
    }

    /** The texts of what has the focus itself. */
    private fun focusedTexts(): List<String> =
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNodes()
            .flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }

    private fun focused(tag: String): Boolean =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true

    /** The demo answers after a moment, on the main thread's clock. */
    private fun waitForTheDemo(there: () -> Boolean) {
        repeat(10) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            compose.waitForIdle()
            if (there()) return
        }
        assertTrue(there())
    }

    /**
     * However the view of a write is closed while it has no answer, the machine's actions stay off, its
     * Actions say why, and the view opens again. Then the same while the machine is followed.
     */
    @Test
    fun `no way of closing the view of a write frees the actions`() {
        demo.homelab.writes.hold = CompletableDeferred()
        sendShutdown()
        val ways = mapOf<String, () -> Unit>(
            "Esc" to ::esc,
            "Back" to ::back,
            "the close button" to { compose.onNodeWithContentDescription("Close").performClick().also { settle() } },
            "the scrim" to { compose.onRoot().performTouchInput { click(Offset(width / 2f, 4f)) }.also { settle() } },
        )
        fun closeEveryWay(when_: String, more: Map<String, () -> Unit> = emptyMap()) = (ways + more).forEach { (way, close) ->
            assertTrue(shown(WriteTags.PROGRESS), "$when_, $way")
            close()
            assertFalse(shown(WriteTags.PROGRESS), "$when_, $way")
            MachineActionKind.entries.forEach { kind -> compose.onNodeWithTag(WriteTags.action(kind)).assertIsNotEnabled() }
            compose.onNodeWithText("No other write until", substring = true).assertExists()
            tap(WriteTags.SHOW_PROGRESS)
        }
        closeEveryWay("no answer")
        demo.homelab.writes.release()
        settle()
        val button = { compose.onNodeWithText("Close").performSemanticsAction(SemanticsActions.OnClick).also { settle() } }
        closeEveryWay("followed", mapOf("the button" to { button() }))
        assertEquals(1, sent())
    }

    /** The lock counts at once, not with the frame that takes the screens away. */
    @Test
    fun `between the lock and the next frame no key does anything and the overview is empty`() {
        openMembers()
        assertTrue("Refresh" in overview(), "unlocked, the overview has its keys")
        compose.runOnUiThread {
            lock.lockNow()
            assertEquals(emptyList(), overview())
            send(KeyEvent.KEYCODE_R, KeyEvent.ACTION_DOWN, KeyEvent.META_CTRL_ON)
            send(KeyEvent.KEYCODE_R, KeyEvent.ACTION_UP, KeyEvent.META_CTRL_ON)
            send(KeyEvent.KEYCODE_ESCAPE, KeyEvent.ACTION_DOWN)
            send(KeyEvent.KEYCODE_ESCAPE, KeyEvent.ACTION_UP)
        }
        settle()
        assertTrue(shown(LockTags.SCREEN))
        assertEquals(emptyList(), overview())
        unlock()
        assertTrue(shown(MembersTags.member(WORKER)), "Esc did not leave the list")
        val calls = demo.homelab.calls.size
        press(KeyEvent.KEYCODE_R, KeyEvent.META_CTRL_ON)
        assertTrue(demo.homelab.calls.size > calls, "unlocked, Ctrl+R refreshes")
    }

    /** The first press moves the focus into the filter, which must not get the repeats of a key held a moment longer. */
    @Test
    fun `a slash held in a log types nothing into its filter`() {
        openMachine()
        tap(MachineTags.KERNEL_LOG)
        fun filter() = compose.onNodeWithTag(LogsTags.FILTER).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text
        fun slash(action: Int, repeat: Int = 0) {
            compose.runOnUiThread { compose.activity.dispatchKeyEvent(KeyEvent(0, 0, action, KeyEvent.KEYCODE_SLASH, repeat)) }
            settle()
        }
        repeat(4) { slash(KeyEvent.ACTION_DOWN, repeat = it) }
        slash(KeyEvent.ACTION_UP)
        compose.onNodeWithTag(LogsTags.FILTER).assertIsFocused()
        assertEquals("", filter())
        slash(KeyEvent.ACTION_DOWN)
        slash(KeyEvent.ACTION_UP)
        assertEquals("/", filter(), "pressed again it is a character")
    }

    /** Android takes a held key away with a key up of its own when the window loses the focus. */
    @Test
    fun `an Esc that Android took away does nothing`() {
        openMembers()
        compose.runOnUiThread {
            send(KeyEvent.KEYCODE_ESCAPE, KeyEvent.ACTION_DOWN)
            send(KeyEvent.KEYCODE_ESCAPE, KeyEvent.ACTION_UP, flags = KeyEvent.FLAG_CANCELED)
        }
        settle()
        assertTrue(shown(MembersTags.member(WORKER)))
        esc()
        assertFalse(shown(MembersTags.member(WORKER)))
    }

    /**
     * A key of [code] pressed in another window and held while that window closes, as Android hands it on (such as
     * Enter held in the system's PIN prompt): its repeats, with the time of the press, then its release. [there]
     * happens while the other window has the focus, [back] once poctos has it again and before the first repeat.
     */
    private fun heldFromElsewhere(code: Int, meta: Int = 0, there: () -> Unit = {}, back: () -> Unit = {}) {
        focusWindow(false)
        val down = SystemClock.uptimeMillis()
        there()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        focusWindow(true)
        back()
        for (repeat in 20..23) {
            sendAt(down, KeyEvent.ACTION_DOWN, code, repeat, meta)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        }
        sendAt(down, KeyEvent.ACTION_UP, code, meta = meta)
        settle()
    }

    private fun sendAt(down: Long, action: Int, code: Int, repeat: Int = 0, meta: Int = 0, flags: Int = 0) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(down, SystemClock.uptimeMillis(), action, code, repeat, meta, 0, 0, flags))
        }
        settle()
    }

    /** Through the view root, as Android does it, see `LockPromptWiringTest`. */
    private fun focusWindow(has: Boolean) {
        compose.runOnUiThread { Shadow.extract<ShadowViewRootImpl>(compose.activity.window.decorView.parent).callWindowFocusChanged(has) }
        settle()
    }

    private fun focusOn(tag: String) {
        compose.onNodeWithTag(tag).requestFocus()
        settle()
        compose.onNodeWithTag(tag).assertIsFocused()
    }

    /** The prompt's Enter, held on, closed the window that it had just opened. */
    @Test
    fun `an Enter held in the prompt for the window presses nothing in poctos`() {
        openMachine()
        for (code in PRESSING) {
            heldFromElsewhere(code, there = { tap(WriteTags.OPEN_WINDOW) }, back = { focusOn(WriteTags.CLOSE_WINDOW) })
            assertTrue(shown(WriteTags.CLOSE_WINDOW), "key $code")
            press(code)
            assertTrue(shown(WriteTags.OPEN_WINDOW), "pressed anew, key $code closes the window")
        }
    }

    /** Android or a keyboard app may keep the first key down of a press to itself: what follows is poctos's all the same. */
    @Test
    fun `a press that began in this window acts without its first key down`() {
        openMachine()
        tap(WriteTags.OPEN_WINDOW)
        focusWindow(false)
        focusWindow(true)
        focusOn(WriteTags.CLOSE_WINDOW)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        val down = SystemClock.uptimeMillis()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        sendAt(down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, repeat = 1)
        sendAt(down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)
        assertTrue(shown(WriteTags.OPEN_WINDOW))
    }

    /** As in the prompt for the window, over the unlock prompt, and for the keys of the app. */
    @Test
    fun `a key held over the unlock does nothing in the app`() {
        openMembers()
        for ((code, meta) in listOf(
            KeyEvent.KEYCODE_ENTER to 0,
            KeyEvent.KEYCODE_R to KeyEvent.META_CTRL_ON,
            KeyEvent.KEYCODE_ESCAPE to 0,
        )) {
            compose.runOnUiThread { lock.lockNow() }
            settle()
            var calls = 0
            heldFromElsewhere(code, meta, there = ::unlock, back = {
                focusOn(MembersTags.member(WORKER))
                calls = demo.homelab.calls.size
            })
            assertTrue(shown(MembersTags.member(WORKER)), "key $code")
            assertFalse(shown(WriteTags.OPEN_WINDOW), "key $code")
            assertEquals(calls, demo.homelab.calls.size, "key $code")
        }
    }

    /** The sheet of [kind] with the name typed and the focus on its button. */
    private fun typedWrite(kind: MachineActionKind): SemanticsNodeInteraction {
        openSheet(kind)
        compose.onNodeWithTag(TYPED_FIELD_TAG).performTextInput(WORKER)
        settle()
        val button = compose.onNodeWithText(if (kind == MachineActionKind.REBOOT) "Reboot $WORKER" else "Shut down $WORKER")
        button.requestFocus()
        settle()
        return button.assertIsFocused()
    }

    /** A reboot asks for the hostname, as a shutdown does. A press on its button, however long, does nothing before. */
    @Test
    fun `a reboot needs the exact hostname`() {
        openSheet(MachineActionKind.REBOOT)
        assertEquals("", typed())
        val button = compose.onNodeWithText("Reboot $WORKER")
        for (name in listOf("", "talos-worker", "Talos-worker-1", "$WORKER ")) {
            compose.onNodeWithTag(TYPED_FIELD_TAG).performTextReplacement(name)
            settle()
            button.assertIsNotEnabled()
            button.performTouchInput { longClick(durationMillis = 2_000) }
            settle()
            assertEquals(0, sent(), "typed: $name")
        }
        compose.onNodeWithTag(TYPED_FIELD_TAG).performTextReplacement(WORKER)
        settle()
        press(KeyEvent.KEYCODE_ENTER)
        assertEquals(0, sent(), "Enter in the field confirms nothing")
        button.performClick()
        settle()
        assertEquals(listOf(MachineAction.Reboot), demo.homelab.writes.sent.map { it.action })
    }

    /** The Enter of another window does not confirm, and a focus gained twice, as Android may hand it on, takes no press away. */
    @Test
    fun `only a press of this window confirms a typed reboot`() {
        val button = typedWrite(MachineActionKind.REBOOT)
        for (code in PRESSING) {
            heldFromElsewhere(code, back = { button.requestFocus() })
            assertEquals(0, sent(), "key $code")
        }
        val down = SystemClock.uptimeMillis()
        sendAt(down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)
        focusWindow(true)
        sendAt(down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)
        assertEquals(1, sent())
    }

    /** [code] pressed and taken away by a loss of the focus; its canceled release comes [before] the loss or after it. */
    private fun pressTakenAway(code: Int, before: Boolean) {
        val at = SystemClock.uptimeMillis()
        sendAt(at, KeyEvent.ACTION_DOWN, code)
        if (!before) focusWindow(false)
        sendAt(at, KeyEvent.ACTION_UP, code, flags = KeyEvent.FLAG_CANCELED)
        if (before) focusWindow(false)
        focusWindow(true)
    }

    /** Compose clicks on a canceled release as on any other, and the typed shutdown went out. */
    @Test
    fun `a press that Android took away does not confirm a typed shutdown`() = aPressTakenAwayConfirmsNothing(MachineActionKind.SHUTDOWN)

    @Test
    fun `a press that Android took away does not confirm a typed reboot`() = aPressTakenAwayConfirmsNothing(MachineActionKind.REBOOT)

    private fun aPressTakenAwayConfirmsNothing(kind: MachineActionKind) {
        typedWrite(kind)
        for (code in PRESSING) {
            pressTakenAway(code, before = true)
            assertEquals(0, sent(), "key $code, before the loss")
            pressTakenAway(code, before = false)
            assertEquals(0, sent(), "key $code, after the loss")
        }
        press(KeyEvent.KEYCODE_ENTER)
        assertEquals(1, sent(), "the next whole press confirms, once")
    }

    @Test
    fun `a press that Android took away does not remove a cluster`() {
        unlock()
        val name = DemoTalos.homelab.name
        tap(HomeTags.MANAGE)
        tap(HomeTags.remove(name))
        focusOn(HomeTags.CONFIRM_REMOVAL)
        pressTakenAway(KeyEvent.KEYCODE_ENTER, before = true)
        pressTakenAway(KeyEvent.KEYCODE_SPACE, before = false)
        assertTrue(shown(HomeTags.CONFIRM_REMOVAL))
        press(KeyEvent.KEYCODE_SPACE)
        assertFalse(shown(HomeTags.CONFIRM_REMOVAL))
        assertFalse(shown(HomeTags.cluster(name)))
    }

    private fun typed() = compose.onNodeWithTag(
        TYPED_FIELD_TAG,
    ).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        settle()
    }

    @Test
    fun `a rotation keeps the typed name and a closed sheet loses it`() = theTypedNameTurnsWithThePhone(MachineActionKind.SHUTDOWN)

    @Test
    fun `a rotation keeps the typed name and a closed sheet loses it, of a reboot`() =
        theTypedNameTurnsWithThePhone(MachineActionKind.REBOOT)

    private fun theTypedNameTurnsWithThePhone(kind: MachineActionKind) {
        typedWrite(kind)
        recreate()
        assertEquals(WORKER, typed())
        esc()
        assertFalse(shown(WriteTags.SHEET))
        tap(WriteTags.action(kind))
        assertEquals("", typed())
    }

    /** The process dies in the background, so the saved state is there and the ViewModels are not. */
    @Test
    fun `a typed name does not come back after the process died`() = theTypedNameDiesWithTheProcess(MachineActionKind.SHUTDOWN)

    @Test
    fun `a typed name does not come back after the process died, of a reboot`() = theTypedNameDiesWithTheProcess(MachineActionKind.REBOOT)

    private fun theTypedNameDiesWithTheProcess(kind: MachineActionKind) {
        typedWrite(kind)
        val old = compose.activity
        compose.runOnUiThread {
            old.lifecycle.addObserver(
                LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_DESTROY) {
                        old.viewModelStore.clear()
                        lock.lockNow()
                    }
                },
            )
        }
        recreate()
        assertTrue(shown(LockTags.SCREEN))
        unlock()
        assertFalse(shown(WriteTags.SHEET))
        tap(WriteTags.OPEN_WINDOW)
        tap(WriteTags.action(kind))
        assertEquals("", typed())
    }

    /** The lock closes sheets, not the view of a write on its way: what was sent is not undone and not called unsent. */
    @Test
    fun `a lock while a write is on its way keeps its progress and the actions off`() {
        val writes = demo.homelab.writes
        writes.hold = CompletableDeferred()
        sendShutdown()
        compose.runOnUiThread { lock.lockNow() }
        settle()
        assertTrue(shown(LockTags.SCREEN))
        unlock()
        assertTrue(shown(WriteTags.PROGRESS))
        compose.onNodeWithText("Not sent", substring = true).assertDoesNotExist()
        esc()
        tap(WriteTags.OPEN_WINDOW)
        MachineActionKind.entries.forEach { kind -> compose.onNodeWithTag(WriteTags.action(kind)).assertIsNotEnabled() }
        assertTrue(shown(WriteTags.SHOW_PROGRESS))
        assertEquals(1, writes.sent.size)
        assertEquals(0, sent(), "nothing more in the session after the unlock")
    }

    /**
     * `/` gives the filter the focus, and a keyboard app that is shown then sees the key before the
     * activity does. This one types every key down that reaches it, as Gboard does, and keeps the release.
     */
    @Test
    fun `a slash held in a log types nothing through a keyboard app`() {
        openMachine()
        tap(MachineTags.KERNEL_LOG)
        fun filter() = compose.onNodeWithTag(LogsTags.FILTER).fetchSemanticsNode().config
        fun slash(down: Long, action: Int, repeat: Int = 0) {
            var taken = false
            val event = KeyEvent(down, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_SLASH, repeat)
            compose.runOnUiThread { taken = compose.activity.window.decorView.dispatchKeyEventPreIme(event) }
            when {
                taken -> Unit
                filter().getOrNull(SemanticsProperties.Focused) != true -> compose.runOnUiThread {
                    compose.activity.dispatchKeyEvent(event)
                }
                action == KeyEvent.ACTION_DOWN -> compose.onNodeWithTag(LogsTags.FILTER).performTextInput("/")
            }
            settle()
        }
        fun hold() {
            val down = SystemClock.uptimeMillis()
            for (repeat in 0..3) {
                slash(down, KeyEvent.ACTION_DOWN, repeat)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            }
            slash(down, KeyEvent.ACTION_UP)
        }
        hold()
        compose.onNodeWithTag(LogsTags.FILTER).assertIsFocused()
        assertEquals("", filter().getOrNull(SemanticsProperties.EditableText)?.text)
        hold()
        assertEquals(
            "////",
            filter().getOrNull(SemanticsProperties.EditableText)?.text,
            "pressed in the filter it is a character that repeats",
        )
    }

    @Test
    fun `a slash still held takes no other key from a keyboard app`() {
        openMachine()
        tap(MachineTags.KERNEL_LOG)
        val down = SystemClock.uptimeMillis()
        fun takenFromKeyboardApp(key: Int, repeat: Int): Boolean {
            var taken = false
            val event = KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, key, repeat)
            compose.runOnUiThread { taken = compose.activity.window.decorView.dispatchKeyEventPreIme(event) }
            settle()
            return taken
        }
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SLASH, 0))
        }
        settle()
        compose.onNodeWithTag(LogsTags.FILTER).assertIsFocused()
        assertTrue(takenFromKeyboardApp(KeyEvent.KEYCODE_SLASH, repeat = 1))
        assertFalse(takenFromKeyboardApp(KeyEvent.KEYCODE_A, repeat = 0))
        assertFalse(takenFromKeyboardApp(KeyEvent.KEYCODE_A, repeat = 1))
    }

    /** The sheet stood there after the unlock, its window long closed. */
    @Test
    fun `a lock closes the sheet of a write and forgets the typed name`() = theLockTakesTheSheet(MachineActionKind.SHUTDOWN)

    @Test
    fun `a lock closes the sheet of a write and forgets the typed name, of a reboot`() = theLockTakesTheSheet(MachineActionKind.REBOOT)

    private fun theLockTakesTheSheet(kind: MachineActionKind) {
        openSheet(kind)
        compose.onNodeWithTag(TYPED_FIELD_TAG).performTextInput(WORKER)
        compose.runOnUiThread { lock.lockNow() }
        settle()
        assertTrue(shown(LockTags.SCREEN))
        unlock()
        assertFalse(shown(WriteTags.SHEET))
        tap(WriteTags.OPEN_WINDOW)
        tap(WriteTags.action(kind))
        assertEquals("", typed())
        assertEquals(0, sent())
    }

    private companion object {
        /** The keys that press a button. */
        val PRESSING = listOf(KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DPAD_CENTER)
        const val WORKER = "talos-worker-1"
        val LOG_LINE = hasClickAction() and
            SemanticsMatcher("a line of the log") { "log:" in it.config.getOrNull(SemanticsProperties.TestTag).orEmpty() }
    }
}

/** The app on [DemoGraph], with the clusters of the tests (`DemoTalos`): the real graph needs the AndroidKeyStore and SQLCipher, which Robolectric has not. */
class DemoApplication : PoctosApplication() {
    override val graph: DemoGraph by lazy { DemoGraph(createGraphFactory<AppGraph.Factory>().create(this)) }
}

/** The app's graph with fakes behind the lock and the screens, and everything else the app's own. */
class DemoGraph(app: AppGraph, override val localDatabase: LocalDatabase = FakeLocalDatabase()) : AppGraph by app {
    private val clusters = FakeClusterRepository(
        // The certificate of the tests' own homelab may only read.
        DemoTalos.clusters.map { it.copy(identity = it.identity.copy(roles = Fixtures.roles(TalosRole.ADMIN))) },
    )
    private val fakes = FakeClusterSessions(script = DemoTalos::script)

    /** The fakes' sessions, and the app's own for the demo cluster. */
    private val sessions = object : ClusterSessions by fakes {
        private val demo = MutableStateFlow<ClusterSession?>(null)

        override val live = combine(fakes.live, demo) { all, demo -> all + listOfNotNull(demo) }
            .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), SharingStarted.Eagerly, fakes.live.value)

        override suspend fun open(id: ClusterId): Outcome<ClusterSession> {
            if (!id.isDemo) return fakes.open(id)
            demo.value?.let { return Outcome.Success(it) }
            val opened = demoCluster.create(checkNotNull(clusters.find(id))) { error("the demo asked for an identity") }
            return opened.also { demo.value = (it as Outcome.Success).value }
        }
    }
    private val vault = FakeCredentialVault(unlocked = true)
    private val time = TestTime(Instant.parse("2026-12-05T10:00:00Z"))
    private val network = FakeLocalNetworkAccess()
    private val sorts = FakeListSortStore()
    private val pock8s = FakePock8sApp()
    private val log = DemoActionLog(FakeActionLog())
    private val seen = SeenLeaving()
    private val reauth = FakeReauth()
    val marks = TestTimeSource()
    private val authority = TestWriteAuthority(marks, reauth, clusters)
    private val demoCluster = DemoSessionFactory(FakeClusterSessionFactory(), authority.window, time, marks)
    private val holds = MachineHolds(log, time, marks)
    private val certificates = CheckCertificates(FakeCertificateDates(), time)
    private val store = ClusterStore(clusters, vault)
    val homelab: FakeClusterSession get() = fakes.session(DemoTalos.homelab.id)

    override val appLock = AppLock(
        UnlockApp(vault, sessions),
        LockApp(sessions, vault, authority.window),
        vault.state,
        marks,
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        authority.window,
        onLock = {},
        canPrompt = { false },
        resetApp = ResetApp(sessions, authority.window, store, localDatabase, vault)::invoke,
        mayStartOver = MayStartOver(localDatabase)::invoke,
    )
    override val clusterRepository: ClusterRepository = clusters
    override val whileUnlocked = WhileUnlocked(sessions)
    override val observeVaultState = ObserveVaultState(vault)
    override val importClusters = ImportClusters(store, SequentialIds("id-"), time)
    override val previewTalosconfig =
        PreviewTalosconfig(FakeTalosconfigReader(Outcome.Success(TalosconfigPreview("lab", listOf(Fixtures.context("lab"))))), clusters)
    override val shellUseCases = ShellUseCases(
        ObserveClusters(clusters),
        RemoveCluster(clusters, vault, sessions, authority.window),
        certificates,
        ObserveWriteWindows(authority.window),
        ObserveClusterListLoss(localDatabase),
        AcknowledgeClusterListLoss(localDatabase),
        AddDemoCluster(clusters, DemoClusterRow(), time),
    )
    override val machineUseCases = MachineUseCases(
        LoadMembers(sessions, clusters),
        LoadMachineStatus(sessions),
        LoadMachine(sessions),
        ObserveReloads(sessions),
        RequestLocalNetworkAccess(network, sessions),
        whileUnlocked,
        LoadEtcdStatus(sessions),
        LoadEtcdMembers(sessions),
        LoadCertificateNotices(clusters, certificates),
        LoadUnusableEntries(clusters),
        LoadDisks(sessions),
        LoadNetwork(sessions),
        LoadMounts(sessions),
        LoadListSort(sorts),
        SaveListSort(sorts),
        FindKubernetesApi(sessions),
        CheckPock8s(pock8s),
        OpenInPock8s(pock8s, sessions),
    )
    override val machineWritesUseCases = MachineWritesUseCases(
        ObserveWriteAccess(clusters, authority.window),
        RequestWriteWindow(clusters, authority.window, reauth, authority.openWriteWindow),
        CloseWriteWindow(authority.window),
        ObserveLastWrite(clusters, log),
        ObserveWriteHold(clusters, holds),
        PlanMachineWrite(clusters, sessions, authority.window, log, seen, time),
        authority.sendMachineWrite(clusters, sessions, log, seen, time, SequentialIds("attempt-"), holds),
        FollowMachineWrite(sessions, marks, seen, time, holds),
        ObserveReloads(sessions),
        whileUnlocked,
    )
    override val logsUseCases = LogsUseCases(
        FollowLog(sessions),
        ObserveReloads(sessions),
        RequestLocalNetworkAccess(network, sessions),
        whileUnlocked,
    )
}
