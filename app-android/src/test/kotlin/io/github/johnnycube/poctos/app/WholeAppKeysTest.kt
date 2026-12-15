package io.github.johnnycube.poctos.app

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.test.core.app.ApplicationProvider
import dev.zacsweers.metro.createGraphFactory
import io.github.johnnycube.poctos.app.lock.AppLock
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeCertificateDates
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSession
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeListSortStore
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
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckCertificates
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import io.github.johnnycube.poctos.domain.usecase.cluster.ImportClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.LoadCertificateNotices
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveVaultState
import io.github.johnnycube.poctos.domain.usecase.cluster.PreviewTalosconfig
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster
import io.github.johnnycube.poctos.domain.usecase.cluster.RequestLocalNetworkAccess
import io.github.johnnycube.poctos.domain.usecase.list.LoadListSort
import io.github.johnnycube.poctos.domain.usecase.list.SaveListSort
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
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
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteWindows
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.RequestWriteWindow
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
import io.github.johnnycube.poctos.ui.write.TYPED_FIELD_TAG
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowViewRootImpl

/**
 * The whole app behind its lock, on demo machines: what Esc and Back do to everything that opens over a screen, how the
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

    private fun openShutdownSheet() {
        openMachine()
        tap(WriteTags.OPEN_WINDOW)
        tap(WriteTags.action(MachineActionKind.SHUTDOWN))
        assertTrue(shown(TYPED_FIELD_TAG))
    }

    private fun sendShutdown() {
        openShutdownSheet()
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
        openShutdownSheet()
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
        tap(HomeTags.ADD)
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

    /**
     * Review M1: however the view of a write is closed while it has no answer, the machine's actions stay off, its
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

    /** Review M2: the lock counts at once, not with the frame that takes the screens away. */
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

    /** Review L1: the first press moves the focus into the filter, which must not get the repeats of a key held a moment longer. */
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

    /** Review L4: Android takes a held key away with a key up of its own when the window loses the focus. */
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
     * A key of [code] pressed in another window and held while that window closes, as Android hands it on (the walk of
     * 0.6.0, H3: Enter held in the system's PIN prompt): its repeats, with the time of the press, then its release. [there]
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

    /** H3 of the walk: the prompt's Enter, held on, closed the window that it had just opened. */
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
        for ((code, meta) in listOf(KeyEvent.KEYCODE_ENTER to 0, KeyEvent.KEYCODE_R to KeyEvent.META_CTRL_ON, KeyEvent.KEYCODE_ESCAPE to 0)) {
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

    /** The sheet of a reboot with the focus on its button, and a way to let time pass by hand. */
    private fun focusedHold(): (Long) -> Unit {
        openMachine()
        tap(WriteTags.OPEN_WINDOW)
        tap(WriteTags.action(MachineActionKind.REBOOT))
        val button = compose.onNodeWithContentDescription("Reboot $WORKER")
        button.requestFocus()
        settle()
        button.assertIsFocused()
        // By hand from here: a clock that runs until nothing moves would end every hold at once.
        compose.mainClock.autoAdvance = false
        return { millis ->
            compose.mainClock.advanceTimeBy(millis)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        }
    }

    /** A hold needs its whole second on the button: neither a press from elsewhere nor one cut by a lost focus confirms. */
    @Test
    fun `a hold to reboot begins and ends in this window`() {
        val wait = focusedHold()

        focusWindow(false)
        val elsewhere = SystemClock.uptimeMillis()
        focusWindow(true)
        wait(1)
        sendAt(elsewhere, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, repeat = 9)
        wait(1_500)
        assertEquals(0, sent(), "held since another window")
        sendAt(elsewhere, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)

        val here = SystemClock.uptimeMillis()
        sendAt(here, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)
        wait(500)
        focusWindow(false)
        // Android ends the press with a release of its own; it can come after the focus went.
        sendAt(here, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, flags = KeyEvent.FLAG_CANCELED)
        wait(1_500)
        focusWindow(true)
        sendAt(here, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, repeat = 60)
        wait(1_500)
        sendAt(here, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)
        assertEquals(0, sent(), "cut by a lost focus")

        val whole = SystemClock.uptimeMillis()
        sendAt(whole, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)
        wait(1_100)
        sendAt(whole, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)
        assertEquals(1, sent(), "held here for its second")
    }

    /** A second gain without a loss, as Android may hand it on, takes no press away: let go early, the hold must still end. */
    @Test
    fun `a focus gained twice in a hold leaves its release alone`() {
        val wait = focusedHold()
        val at = SystemClock.uptimeMillis()
        sendAt(at, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)
        wait(300)
        focusWindow(true)
        sendAt(at, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)
        wait(1_500)
        assertEquals(0, sent())
    }

    /** A key event of the time [at], which reaches the app only now. */
    private fun sendLate(down: Long, at: Long, action: Int, code: Int = KeyEvent.KEYCODE_ENTER, repeat: Int = 0, keyboard: Int = 1) =
        compose.runOnUiThread { compose.activity.dispatchKeyEvent(KeyEvent(down, at, action, code, repeat, 0, keyboard, 0)) }

    private fun holdWords() =
        compose.onNodeWithContentDescription("Reboot $WORKER").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    /** A touch of the time [at] at the middle of the button of a reboot, or [aside] of it. */
    private fun touch(down: Long, at: Long, action: Int, aside: Offset = Offset.Zero) {
        val place = compose.onNodeWithContentDescription("Reboot $WORKER").fetchSemanticsNode().boundsInWindow.center + aside
        compose.runOnUiThread { dispatch(fingers(down, at, action, listOf(place))) }
    }

    /** Always the same device and tool: Compose ends a touch whose next event names another one. */
    private fun fingers(down: Long, at: Long, action: Int, places: List<Offset>): MotionEvent {
        val ids = places.indices.map { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = places.map { MotionEvent.PointerCoords().apply { x = it.x; y = it.y } }
        return MotionEvent.obtain(
            down, at, action, places.size, ids.toTypedArray(), coords.toTypedArray(), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
    }

    private fun dispatch(event: MotionEvent) {
        compose.activity.dispatchTouchEvent(event)
        event.recycle()
    }

    /**
     * Row M1.4 of the walk: Enter let go after 0.922 s, and the reboot went out, as the release was still on its way when
     * the second was over. What counts is when the key or the finger was let go, not when the app came to it.
     */
    @Test
    fun `a hold is judged by the times of its press and its release`() {
        val wait = focusedHold()
        for ((held, late) in listOf(922L to 1_100L, 999L to 3_000L)) {
            val byKey = SystemClock.uptimeMillis()
            sendLate(byKey, byKey, KeyEvent.ACTION_DOWN)
            wait(late)
            assertEquals(0, sent(), "nothing goes out before the key is let go")
            sendLate(byKey, byKey + held, KeyEvent.ACTION_UP)
            wait(1_500)
            assertEquals(0, sent(), "Enter held $held ms, its release $late ms after the press")

            val byTouch = SystemClock.uptimeMillis()
            touch(byTouch, byTouch, MotionEvent.ACTION_DOWN)
            wait(late)
            assertEquals(0, sent(), "nothing goes out before the finger is lifted")
            touch(byTouch, byTouch + held, MotionEvent.ACTION_UP)
            wait(1_500)
            assertEquals(0, sent(), "touched $held ms, the release $late ms after the press")
        }
        val down = SystemClock.uptimeMillis()
        sendLate(down, down, KeyEvent.ACTION_DOWN)
        wait(5_000)
        assertEquals(0, sent(), "never let go")
        sendLate(down, down + 1_000, KeyEvent.ACTION_UP)
        assertEquals(1, sent(), "a whole second")
    }

    @Test
    fun `a whole second by touch confirms once, also when the app came late to the press`() {
        val wait = focusedHold()
        val down = SystemClock.uptimeMillis()
        wait(900)
        touch(down, down, MotionEvent.ACTION_DOWN)
        wait(50)
        touch(down, down + 1_000, MotionEvent.ACTION_UP)
        assertEquals(1, sent())
        wait(3_000)
        assertEquals(1, sent())
    }

    /** Each after more than a second, with a plain release behind it: only an undisturbed press confirms. */
    @Test
    fun `a hold that anything came between confirms nothing`() {
        val wait = focusedHold()
        fun key(what: String, goesOn: Boolean = true, between: (Long) -> Unit) {
            compose.onNodeWithContentDescription("Reboot $WORKER").requestFocus()
            val down = SystemClock.uptimeMillis()
            sendLate(down, down, KeyEvent.ACTION_DOWN)
            wait(1_200)
            between(down)
            wait(100)
            if (goesOn) sendLate(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, repeat = 20)
            wait(1_200)
            sendLate(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP)
            wait(300)
            assertEquals(0, sent(), what)
        }
        key("a canceled release", goesOn = false) { down -> sendAt(down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, flags = KeyEvent.FLAG_CANCELED) }
        key("the window lost the focus and has it again") {
            focusWindow(false)
            wait(100)
            focusWindow(true)
        }
        // Its repeats would press "Keep running", which then has the focus.
        key("the button lost the focus", goesOn = false) { compose.onNodeWithText("Keep running").requestFocus() }
        key("another key") {
            val at = SystemClock.uptimeMillis()
            sendLate(at, at, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE)
            sendLate(at, at + 10, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SPACE)
        }
        key("a finger on the button") {
            val at = SystemClock.uptimeMillis()
            touch(at, at, MotionEvent.ACTION_DOWN)
            touch(at, at + 10, MotionEvent.ACTION_UP)
        }

        fun finger(what: String, between: (Long) -> Unit) {
            val down = SystemClock.uptimeMillis()
            touch(down, down, MotionEvent.ACTION_DOWN)
            wait(1_200)
            between(down)
            wait(100)
            touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP)
            wait(300)
            assertEquals(0, sent(), what)
        }
        finger("a canceled touch") { down -> touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL) }
        finger("moved off the button and back") { down ->
            touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, Offset(0f, 400f))
            touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE)
        }
        finger("off the button and back in one batch, as a busy phone hands it over") { down ->
            val place = compose.onNodeWithContentDescription("Reboot $WORKER").fetchSemanticsNode().boundsInWindow.center
            compose.runOnUiThread {
                val now = SystemClock.uptimeMillis()
                val move = fingers(down, now - 20, MotionEvent.ACTION_MOVE, listOf(place - Offset(0f, 400f)))
                move.addBatch(now, place.x, place.y, 1f, 1f, 0)
                dispatch(move)
            }
        }
        finger("a second finger elsewhere") { down -> twoFingers(down) }
        finger("the window lost the focus") { focusWindow(false).also { focusWindow(true) } }

        key("a lock") { compose.runOnUiThread { lock.lockNow() } }
    }

    /** Review H1: a press is new by the platform's word, also when the release before it was lost or another keyboard has the key down. */
    @Test
    fun `two taps of a key are no hold`() {
        val wait = focusedHold()
        for (second in listOf(1, 2)) {
            val first = SystemClock.uptimeMillis()
            sendLate(first, first, KeyEvent.ACTION_DOWN)
            wait(1_200)
            val again = SystemClock.uptimeMillis()
            sendLate(again, again, KeyEvent.ACTION_DOWN, keyboard = second)
            sendLate(again, again + 50, KeyEvent.ACTION_UP, keyboard = second)
            wait(300)
            assertEquals(0, sent(), "the second tap on keyboard $second")
            sendLate(first, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP)
            wait(300)
            assertEquals(0, sent(), "and the first key let go")
        }
        val whole = SystemClock.uptimeMillis()
        sendLate(whole, whole, KeyEvent.ACTION_DOWN)
        for (repeat in 1..20) {
            wait(60)
            sendLate(whole, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, repeat = repeat)
        }
        assertEquals("Let go to confirm", holdWords())
        sendLate(whole, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP)
        assertEquals(1, sent(), "a proper hold with its repeats")
    }

    /** Review H2: a hold that could send nothing does not begin, so the button never asks to let go for nothing. */
    @Test
    fun `no hold begins in a window behind another or beside a resting finger`() {
        val wait = focusedHold()
        val place = compose.onNodeWithContentDescription("Reboot $WORKER").fetchSemanticsNode().boundsInWindow.center

        fun behind(comes: Boolean) {
            focusWindow(false)
            wait(100)
            val down = SystemClock.uptimeMillis()
            touch(down, down, MotionEvent.ACTION_DOWN)
            if (comes) focusWindow(true)
            wait(1_200)
            assertEquals("Press and hold", holdWords(), "the focus comes: $comes")
            touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP)
            wait(300)
            assertEquals(0, sent(), "the focus comes: $comes")
            focusWindow(true)
            wait(100)
        }
        behind(comes = false)
        behind(comes = true)

        val rest = place - Offset(0f, 120f)
        val down = SystemClock.uptimeMillis()
        compose.runOnUiThread { dispatch(fingers(down, down, MotionEvent.ACTION_DOWN, listOf(rest))) }
        wait(100)
        for (action in listOf(MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP)) {
            val second = action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            compose.runOnUiThread { dispatch(fingers(down, SystemClock.uptimeMillis(), second, listOf(rest, place))) }
            wait(1_200)
            assertEquals("Press and hold", holdWords())
        }
        val key = SystemClock.uptimeMillis()
        compose.onNodeWithContentDescription("Reboot $WORKER").requestFocus()
        sendLate(key, key, KeyEvent.ACTION_DOWN)
        wait(1_200)
        assertEquals("Press and hold", holdWords(), "a key beside the finger")
        sendLate(key, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP)
        compose.runOnUiThread { dispatch(fingers(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, listOf(rest))) }
        wait(300)
        assertEquals(0, sent())
        val whole = SystemClock.uptimeMillis()
        touch(whole, whole, MotionEvent.ACTION_DOWN)
        touch(whole, whole + 1_000, MotionEvent.ACTION_UP)
        assertEquals(1, sent(), "alone and in front")
    }

    /** Review H4: what a mouse does with its other buttons confirms nothing anywhere else either. */
    @Test
    fun `only the primary button of a mouse holds`() {
        val wait = focusedHold()
        val place = compose.onNodeWithContentDescription("Reboot $WORKER").fetchSemanticsNode().boundsInWindow.center
        fun pointer(tool: Int, source: Int, vararg buttons: Int) {
            val down = SystemClock.uptimeMillis()
            for ((step, pressed) in (buttons.toList() + 0).withIndex()) {
                val action = if (step == 0) MotionEvent.ACTION_DOWN else if (step == buttons.size) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE
                val id = MotionEvent.PointerProperties().apply { id = 0; toolType = tool }
                val at = MotionEvent.PointerCoords().apply { x = place.x; y = place.y }
                compose.runOnUiThread {
                    dispatch(MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, arrayOf(id), arrayOf(at), 0, pressed, 1f, 1f, 3, 0, source, 0))
                }
                wait(1_200)
            }
        }
        val (mouse, primary, secondary) = Triple(MotionEvent.TOOL_TYPE_MOUSE, MotionEvent.BUTTON_PRIMARY, MotionEvent.BUTTON_SECONDARY)
        pointer(mouse, InputDevice.SOURCE_MOUSE, secondary)
        assertEquals(0, sent(), "the secondary button")
        pointer(mouse, InputDevice.SOURCE_MOUSE, MotionEvent.BUTTON_TERTIARY)
        assertEquals(0, sent(), "the wheel")
        pointer(mouse, InputDevice.SOURCE_MOUSE, primary, primary or secondary, primary)
        assertEquals(0, sent(), "the secondary button in between")
        pointer(mouse, InputDevice.SOURCE_MOUSE, primary)
        assertEquals(1, sent(), "the primary button")
    }

    @Test
    fun `a stylus holds like a finger`() {
        val wait = focusedHold()
        val place = compose.onNodeWithContentDescription("Reboot $WORKER").fetchSemanticsNode().boundsInWindow.center
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val id = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
            val at = MotionEvent.PointerCoords().apply { x = place.x; y = place.y }
            compose.runOnUiThread {
                dispatch(
                    MotionEvent.obtain(
                        down, SystemClock.uptimeMillis(), action, 1, arrayOf(id), arrayOf(at), 0, 0, 1f, 1f, 4, 0, InputDevice.SOURCE_STYLUS, 0,
                    ),
                )
            }
            wait(1_100)
        }
        assertEquals(1, sent())
    }

    /** Review H5: the release looks for itself; no frame comes between it and what went before. */
    @Test
    fun `a key elsewhere ends the hold of a finger, also without a frame between`() {
        val wait = focusedHold()
        compose.onNodeWithText("Keep running").requestFocus()
        val place = compose.onNodeWithContentDescription("Reboot $WORKER").fetchSemanticsNode().boundsInWindow.center
        for (frames in listOf(true, false)) {
            val down = SystemClock.uptimeMillis()
            touch(down, down, MotionEvent.ACTION_DOWN)
            wait(1_200)
            val key = SystemClock.uptimeMillis()
            fun letter() = listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)
                .forEach { compose.activity.dispatchKeyEvent(KeyEvent(key, key, it, KeyEvent.KEYCODE_A, 0)) }
            fun release() = dispatch(fingers(down, key, MotionEvent.ACTION_UP, listOf(place)))
            if (frames) {
                compose.runOnUiThread(::letter)
                wait(100)
                compose.runOnUiThread(::release)
            } else {
                compose.runOnUiThread {
                    letter()
                    release()
                }
            }
            wait(300)
            assertEquals(0, sent(), "frames between: $frames")
        }
    }

    /** A second finger comes down on the text above the button, and goes. */
    private fun twoFingers(down: Long) {
        val place = compose.onNodeWithContentDescription("Reboot $WORKER").fetchSemanticsNode().boundsInWindow.center
        for (action in listOf(MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP)) {
            val second = action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            compose.runOnUiThread { dispatch(fingers(down, SystemClock.uptimeMillis(), second, listOf(place, place - Offset(0f, 120f)))) }
        }
    }

    /** The release comes before the next frame could say that the window ended: the send looks at the window itself. */
    @Test
    fun `a window that ends by its time under a hold sends nothing`() {
        val wait = focusedHold()
        val down = SystemClock.uptimeMillis()
        sendLate(down, down, KeyEvent.ACTION_DOWN)
        wait(1_200)
        demo.marks += 11.minutes
        sendLate(down, down + 1_200, KeyEvent.ACTION_UP)
        wait(500)
        assertEquals(0, sent())
    }

    @Test
    fun `a hold does not outlive its activity`() {
        val wait = focusedHold()
        val down = SystemClock.uptimeMillis()
        sendLate(down, down, KeyEvent.ACTION_DOWN)
        wait(1_200)
        compose.mainClock.autoAdvance = true
        recreate()
        compose.onNodeWithContentDescription("Reboot $WORKER").requestFocus()
        sendLate(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, repeat = 20)
        sendLate(down, SystemClock.uptimeMillis() + 1_500, KeyEvent.ACTION_UP)
        settle()
        assertEquals(0, sent())
    }

    /** Esc and the lock take the sheet at once, before the frame that removes the button. */
    @Test
    fun `a release right after the sheet went confirms nothing`() {
        val wait = focusedHold()
        val down = SystemClock.uptimeMillis()
        sendLate(down, down, KeyEvent.ACTION_DOWN)
        wait(1_200)
        compose.runOnUiThread {
            compose.activity.onBackPressedDispatcher.onBackPressed()
            compose.activity.dispatchKeyEvent(KeyEvent(down, down + 1_200, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0))
        }
        wait(500)
        assertEquals(0, sent())
        assertFalse(shown(WriteTags.SHEET))
        assertFalse(shown(WriteTags.PROGRESS))
    }

    /** A screen reader confirms by an action. The touch that a double tap and hold may bring along sends no second one. */
    @Test
    fun `an action and a touch at once are one write`() {
        val wait = focusedHold()
        val down = SystemClock.uptimeMillis()
        touch(down, down, MotionEvent.ACTION_DOWN)
        wait(1_200)
        compose.onNodeWithContentDescription("Reboot $WORKER").performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(1, sent())
        compose.runOnUiThread {
            dispatch(fingers(down, down + 1_300, MotionEvent.ACTION_UP, listOf(Offset(10f, 10f))))
        }
        wait(1_500)
        assertEquals(1, sent())
    }

    private fun typedShutdown() {
        openShutdownSheet()
        compose.onNodeWithTag(TYPED_FIELD_TAG).performTextInput(WORKER)
        settle()
        compose.onNodeWithText("Shut down $WORKER").requestFocus()
        settle()
        compose.onNodeWithText("Shut down $WORKER").assertIsFocused()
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

    /** Review M1: Compose clicks on a canceled release as on any other, and the typed shutdown went out. */
    @Test
    fun `a press that Android took away does not confirm a typed shutdown`() {
        typedShutdown()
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

    private fun typed() = compose.onNodeWithTag(TYPED_FIELD_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        settle()
    }

    @Test
    fun `a rotation keeps the typed name and a closed sheet loses it`() {
        typedShutdown()
        recreate()
        assertEquals(WORKER, typed())
        esc()
        assertFalse(shown(WriteTags.SHEET))
        tap(WriteTags.action(MachineActionKind.SHUTDOWN))
        assertEquals("", typed())
    }

    /** Review M2: the process dies in the background, so the saved state is there and the ViewModels are not. */
    @Test
    fun `a typed name does not come back after the process died`() {
        typedShutdown()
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
        tap(WriteTags.action(MachineActionKind.SHUTDOWN))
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
     * H6 of the walk: `/` gives the filter the focus, and a keyboard app that is shown then sees the key before the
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
                filter().getOrNull(SemanticsProperties.Focused) != true -> compose.runOnUiThread { compose.activity.dispatchKeyEvent(event) }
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
        assertEquals("////", filter().getOrNull(SemanticsProperties.EditableText)?.text, "pressed in the filter it is a character that repeats")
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

    /** H4 of the walk: the sheet stood there after the unlock, its window long closed. */
    @Test
    fun `a lock closes the sheet of a write and forgets the typed name`() {
        openShutdownSheet()
        compose.onNodeWithTag(TYPED_FIELD_TAG).performTextInput(WORKER)
        compose.runOnUiThread { lock.lockNow() }
        settle()
        assertTrue(shown(LockTags.SCREEN))
        unlock()
        assertFalse(shown(WriteTags.SHEET))
        tap(WriteTags.OPEN_WINDOW)
        tap(WriteTags.action(MachineActionKind.SHUTDOWN))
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

/** The app on [DemoGraph]: the real graph needs the AndroidKeyStore and SQLCipher, which Robolectric has not. */
class DemoApplication : PoctosApplication() {
    override val graph: DemoGraph by lazy { DemoGraph(createGraphFactory<AppGraph.Factory>().create(this)) }
}

/** The app's graph with fakes behind the lock and the screens, and everything else the app's own. */
class DemoGraph(app: AppGraph) : AppGraph by app {
    private val clusters = FakeClusterRepository(
        // The demo's own certificate may only read.
        DemoTalos.clusters.map { it.copy(identity = it.identity.copy(roles = Fixtures.roles(TalosRole.ADMIN))) },
    )
    private val sessions = FakeClusterSessions(script = DemoTalos::script)
    private val vault = FakeCredentialVault(unlocked = true)
    private val time = TestTime(Instant.parse("2026-12-05T10:00:00Z"))
    private val network = FakeLocalNetworkAccess()
    private val sorts = FakeListSortStore()
    private val pock8s = FakePock8sApp()
    private val log = FakeActionLog()
    private val seen = SeenLeaving()
    private val reauth = FakeReauth()
    val marks = TestTimeSource()
    private val authority = TestWriteAuthority(marks, reauth, clusters)
    private val certificates = CheckCertificates(FakeCertificateDates(), time)
    private val store = ClusterStore(clusters, vault)
    val homelab: FakeClusterSession get() = sessions.session(DemoTalos.homelab.id)

    override val appLock = AppLock(
        UnlockApp(vault, sessions),
        LockApp(sessions, vault, authority.window),
        vault.state,
        marks,
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        authority.window,
        onLock = {},
        canPrompt = { false },
    )
    override val clusterRepository: ClusterRepository = clusters
    override val whileUnlocked = WhileUnlocked(sessions)
    override val observeVaultState = ObserveVaultState(vault)
    override val importClusters = ImportClusters(store, SequentialIds("id-"), time)
    override val previewTalosconfig =
        PreviewTalosconfig(FakeTalosconfigReader(Outcome.Success(TalosconfigPreview("lab", listOf(Fixtures.context("lab"))))), clusters)
    override val shellUseCases = ShellUseCases(
        ObserveClusters(clusters),
        RemoveCluster(clusters, vault, sessions),
        certificates,
        ObserveWriteWindows(authority.window),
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
        ObserveLastWrite(log),
        PlanMachineWrite(clusters, sessions, authority.window, log, seen, time),
        authority.sendMachineWrite(clusters, sessions, log, seen, time, SequentialIds("attempt-")),
        FollowMachineWrite(sessions, marks, seen, time),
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
