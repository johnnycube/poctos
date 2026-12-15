package io.github.johnnycube.poctos.app.lock

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.content.ClipboardManager
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.MainActivity
import io.github.johnnycube.poctos.app.PoctosApplication
import io.github.johnnycube.poctos.app.clipboard.AndroidClipboardPort
import io.github.johnnycube.poctos.app.clipboard.SensitiveClipboard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowViewRootImpl
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/**
 * The real wiring of the lock's prompt, from the window's focus: `MainActivity`'s focus callback, `PoctosApp`'s
 * [LockGate] and `AppLock.unlockOnResume` (pock8s's third device walk, S9, and its review, which poctos shares).
 * [LockGatePromptTest] hands the gate its focus; here the focus comes from the window's view root, as Android gives it:
 * the activity's callback first, then Compose's view.
 *
 * Robolectric gives the window the focus as the activity becomes visible, through the same view root: the first prompt
 * of each test comes from that focus, a later one from the test's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class LockPromptWiringTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val graph get() = (application as PoctosApplication).graph
    private val system get() = application.getSystemService(ClipboardManager::class.java)
    private var scenario: ActivityScenario<MainActivity>? = null

    init {
        shadowOf(application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @After
    fun close() {
        scenario?.close()
    }

    private fun text(): CharSequence? = system.primaryClip?.getItemAt(0)?.text

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun launch(): ActivityScenario<MainActivity> = ActivityScenario.launch(MainActivity::class.java).also {
        scenario = it
        idle()
    }

    private fun ActivityScenario<MainActivity>.hasFocus(): Boolean {
        var has = false
        onActivity { has = it.window.decorView.hasWindowFocus() }
        return has
    }

    /**
     * The window's focus as Android hands it over: through the view root, which records it for `hasWindowFocus` and then
     * dispatches it down the decor view, to the activity's callback first and then to Compose's view. A bare
     * `dispatchWindowFocusChanged` would skip that record, which Compose reads.
     */
    private fun ActivityScenario<MainActivity>.focus(has: Boolean) {
        onActivity { Shadow.extract<ShadowViewRootImpl>(it.window.decorView.parent).callWindowFocusChanged(has) }
        idle()
    }

    /** Asked for: the lock left its first state, a lock without a failure that no prompt has closed yet. */
    private fun prompted() = graph.appLock.state.value != LockState.Locked()

    /** A copy of an ended process, whose clear fell due while the app was away. */
    private fun dueCopy() {
        val ended = CoroutineScope(Job().apply { cancel() })
        SensitiveClipboard(AndroidClipboardPort(application), ended).copy("FAKE-test-value", sensitive = true)
        ShadowSystemClock.advanceBy(102.seconds.toJavaDuration())
    }

    /** The lock's state each time the clipboard changed. */
    private fun statesAtClipChanges(): MutableList<LockState> =
        mutableListOf<LockState>().also { states -> system.addPrimaryClipChangedListener { states += graph.appLock.state.value } }

    /**
     * The window's focus reads the clipboard and clears a due copy before the lock asks for its prompt, which takes the
     * focus away. Planted: a gate that asks at its composition (`focused = true` as the default) prompts before that read.
     */
    @Test
    fun theFocusReadsTheClipboardBeforeTheLockAsksForThePrompt() {
        dueCopy()
        val atClear = statesAtClipChanges()

        launch()

        assertFalse(system.hasPrimaryClip() && text() == "FAKE-test-value", "cleared at the first focus")
        assertEquals(listOf<LockState>(LockState.Locked()), atClear.take(1), "the clear came while the lock had not asked yet")
        assertTrue(prompted(), "the prompt came after the read")
    }

    /**
     * The same on a later lock, from the test's own focus: the prompt waits while the window has none, and the focus's read
     * comes before it. Planted: `onFocused = {}` in `PoctosApp`, which leaves the lock without its prompt.
     */
    @Test
    fun aLaterLockAsksOnlyOnceTheFocusCameAndAfterTheRead() {
        val activity = launch()
        assertTrue(prompted(), "the first lock asked at the first focus")
        activity.focus(false)
        graph.appLock.lockNow()
        idle()
        assertEquals(LockState.Locked(), graph.appLock.state.value, "no focus, no prompt")
        dueCopy()
        val atClear = statesAtClipChanges()

        activity.focus(true)

        assertFalse(system.hasPrimaryClip() && text() == "FAKE-test-value", "cleared at the focus")
        assertEquals(listOf<LockState>(LockState.Locked()), atClear.take(1), "the clear came while the lock had not asked yet")
        assertTrue(prompted(), "asked once the window had the focus")
    }

    /**
     * A resume without the window's focus asks nothing: the window that holds the focus (another app beside poctos in
     * split screen, the system's prompt) would get a prompt over a read that never ran. Planted: the resume's guard
     * on the view's focus dropped.
     */
    @Test
    fun aResumeWithoutTheFocusAsksNothing() {
        val activity = launch()
        activity.focus(false)
        graph.appLock.lockNow()
        idle()

        activity.moveToState(Lifecycle.State.CREATED)
        activity.moveToState(Lifecycle.State.RESUMED)
        idle()

        assertEquals(LockState.Locked(), graph.appLock.state.value, "resumed, but the window has no focus")
    }

    /**
     * Review of 0.5.1, M1, with pock8s's F3: the screen-off lock composes the lock screen while the window can still hold
     * the focus, and the gate asks at once. With the screen off the lock asks nothing (`canPrompt`) and keeps the lock's
     * one prompt: no failure text, and the resume with the screen on asks, because the window has the focus, though the
     * focus key never changed. Here the gate is composed with the focus and the screen off at the launch, the one way to
     * compose it fresh in the real app without an unlock. Planted: `canPrompt` removed, or checked after the epoch is
     * marked.
     */
    @Test
    fun aLockComposedWithTheFocusWhileTheScreenIsOffAsksOnlyAtTheResumeWithTheScreenOn() {
        val power = shadowOf(application.getSystemService(PowerManager::class.java))
        power.setIsInteractive(false)
        val activity = launch()
        assertTrue(activity.hasFocus(), "the gate was composed with the window's focus")
        assertEquals(LockState.Locked(), graph.appLock.state.value, "nothing asked with the screen off, no failure")

        power.setIsInteractive(true)
        activity.moveToState(Lifecycle.State.CREATED)
        activity.moveToState(Lifecycle.State.RESUMED)
        idle()

        assertTrue(prompted(), "asked at the resume, the window having the focus")
    }

    /**
     * The same with the screen on and the device still locked: the power key lit the screen, and the device's lock screen
     * covers poctos. Nothing is asked and the lock keeps its one prompt, which the resume after the device's unlock asks
     * for. Planted: the keyguard's half of `screenOnAndDeviceUnlocked` dropped.
     */
    @Test
    fun aLockComposedWhileTheDeviceIsLockedAsksOnlyOnceItIsUnlocked() {
        val keyguard = shadowOf(application.getSystemService(KeyguardManager::class.java))
        keyguard.setKeyguardLocked(true)
        val activity = launch()
        assertTrue(activity.hasFocus(), "the gate was composed with the window's focus")
        assertEquals(LockState.Locked(), graph.appLock.state.value, "nothing asked over the device's lock screen, no failure")

        keyguard.setKeyguardLocked(false)
        activity.moveToState(Lifecycle.State.CREATED)
        activity.moveToState(Lifecycle.State.RESUMED)
        idle()

        assertTrue(prompted(), "asked once the device was unlocked")
    }

    /**
     * The other half of M1: a lock as the screen goes off asks nothing while the screen is off, not at the focus and
     * not at a resume, and the resume with the screen on asks. That a lock closes a prompt still open is
     * `AppLockTest`'s: Robolectric's keystore ends every prompt at once.
     */
    @Test
    fun aLockWithTheScreenOffAsksOnlyAtTheResumeWithTheScreenOn() {
        val power = shadowOf(application.getSystemService(PowerManager::class.java))
        val activity = launch()
        assertTrue(prompted(), "the launch's prompt")

        power.setIsInteractive(false)
        graph.appLock.lockNow()
        activity.moveToState(Lifecycle.State.CREATED)
        activity.moveToState(Lifecycle.State.RESUMED)
        idle()
        assertEquals(LockState.Locked(), graph.appLock.state.value, "nothing asked with the screen off, no failure")

        power.setIsInteractive(true)
        activity.moveToState(Lifecycle.State.CREATED)
        activity.moveToState(Lifecycle.State.RESUMED)
        idle()
        assertTrue(prompted(), "asked at the resume with the screen on")
    }

    /**
     * The prompt's close reaches the clipboard: the graph hands the lock `retryDueClear`. Robolectric's clipboard can
     * always be read, so no refused read can be staged here (`SensitiveClipboardTest` and `AppLockTest` prove both
     * ends); the graph's source says the wiring as plainly.
     */
    @Test
    fun theGraphHandsThePromptsCloseToTheClipboard() {
        val graph = File("src/main/kotlin/io/github/johnnycube/poctos/app/AppGraph.kt").readText()
        val lock = graph.substringAfter("fun provideAppLock(").substringBefore("\n    )\n")
        assertTrue(Regex("""onPromptClosed\s*=\s*clipboard::retryDueClear\b""").containsMatchIn(lock), lock)
    }

    /** P2-32: the graph hands the lock the sweep of keys without a cluster, on the store the import writes through. */
    @Test
    fun theGraphSweepsTheVaultAfterAnUnlock() {
        val graph = File("src/main/kotlin/io/github/johnnycube/poctos/app/AppGraph.kt").readText()
        val lock = graph.substringAfter("fun provideAppLock(").substringBefore("\n    )\n")
        assertTrue(Regex("""onUnlocked\s*=\s*clusterStore::removeLeftBehind\b""").containsMatchIn(lock), lock)
    }
}
