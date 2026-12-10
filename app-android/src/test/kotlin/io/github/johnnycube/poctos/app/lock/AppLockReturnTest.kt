package io.github.johnnycube.poctos.app.lock

import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.UnlockApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * The return to the app through the platform's triggers, on the device's two clocks, after the process was frozen in the
 * background: neither the timer nor the screen-off broadcast ran, only the clocks moved (pock8s's freezer findings,
 * 2026-12-10). The scheduler of the test stays put while the app is away, as the frozen main thread does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class AppLockReturnTest {
    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }

    private class Away(scope: TestScope) {
        val time = TestTime()
        val clocks = FakeDeviceClocks()
        val screen = FakeScreen()
        val owner = Owner()
        val vault = FakeCredentialVault(unlocked = false)
        val sessions = FakeClusterSessions()
        private val writeWindow = TestWriteAuthority(time).window
        val lock = AppLock(
            unlockApp = UnlockApp(vault, sessions),
            lockApp = LockApp(sessions, vault, writeWindow),
            vaultState = vault.state,
            timeSource = time,
            scope = scope.backgroundScope,
            writeWindow = writeWindow,
            onLock = {},
        )

        init {
            LockTriggers(ApplicationProvider.getApplicationContext<Application>(), lock, clocks, screen).register(owner)
        }

        /** The screen-off broadcast the freezer held, delivered now. */
        fun heldScreenOff() {
            ApplicationProvider.getApplicationContext<Application>().sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            shadowOf(Looper.getMainLooper()).idle()
        }

        fun leave() {
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            owner.lifecycle.currentState = Lifecycle.State.CREATED
        }

        fun awake(time: Duration) {
            clocks.awake(time)
            this.time.advanceBy(time)
        }

        fun asleep(time: Duration) {
            clocks.asleep(time)
            this.time.advanceBy(time)
        }

        fun comeBack() {
            owner.lifecycle.currentState = Lifecycle.State.STARTED
        }

        fun assertUnlocked(message: String) {
            assertEquals(LockState.Unlocked, lock.state.value, message)
            assertEquals(VaultState.Unlocked, vault.state.value, message)
            assertEquals(0, sessions.disposeAllCount, message)
        }
    }

    private fun TestScope.unlocked(): Away = Away(this).also {
        it.lock.unlock()
        runCurrent()
        it.assertUnlocked("unlocked")
    }

    private fun TestScope.assertLocked(away: Away, message: String) {
        assertEquals(LockState.Locked(), away.lock.state.value, "$message: locked before the next frame")
        runCurrent()
        assertEquals(VaultState.Locked, away.vault.state.value, "$message: the vault is locked")
        assertEquals(1, away.sessions.disposeAllCount, "$message: the sessions are closed")
    }

    @Test
    fun `a device that slept while the app was away locks it on return within the timeout`() = runTest {
        val away = unlocked()
        away.leave()
        away.awake(1.seconds)
        away.asleep(2.seconds)
        away.awake(1.seconds)
        away.comeBack()
        assertLocked(away, "slept 2 seconds")
    }

    @Test
    fun `a device that stayed awake keeps the app open on return within the timeout`() = runTest {
        val away = unlocked()
        away.leave()
        away.awake(AppLock.BACKGROUND_TIMEOUT - 1.milliseconds)
        away.comeBack()
        runCurrent()
        away.assertUnlocked("awake, one millisecond short")
    }

    @Test
    fun `a device that stayed awake past the timeout locks the app on return`() = runTest {
        val away = unlocked()
        away.leave()
        away.awake(AppLock.BACKGROUND_TIMEOUT)
        away.comeBack()
        assertLocked(away, "awake, at the timeout")
    }

    /**
     * The lock lands in `ProcessLifecycleOwner`'s ON_START, which runs in the first activity's `onStart`, before its
     * first frame: an observer that starts after the triggers, as every screen does, already sees the lock, and the
     * lock's state never says unlocked after the return.
     */
    @Test
    fun `after a sleep the lock is set before anything that starts with the app sees the state`() = runTest {
        val away = unlocked()
        val seenAtStart = mutableListOf<LockState>()
        away.owner.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    seenAtStart += away.lock.state.value
                }
            },
        )
        val emitted = mutableListOf<LockState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { away.lock.state.collect { emitted += it } }
        away.leave()
        away.asleep(1.seconds)
        emitted.clear()
        away.comeBack()
        assertEquals(listOf<LockState>(LockState.Unlocked, LockState.Locked()), seenAtStart, "first start, then the return")
        assertEquals(listOf<LockState>(LockState.Locked()), emitted, "no state but the lock after the return")
    }

    /**
     * After the return locked, the prompt opens; the screen-off the freezer held arrives 100 to 390 ms later with the
     * screen on. It must not make that unlock discard itself, and it must still lock an app that is unlocked.
     */
    @Test
    fun `the held screen-off after a sleep lock leaves the unlock in progress`() = runTest {
        val away = unlocked()
        away.leave()
        away.asleep(10.seconds)
        away.comeBack()
        assertLocked(away, "slept")
        away.lock.unlockOnResume()
        assertEquals(LockState.Unlocking, away.lock.state.value, "the prompt is open")
        away.heldScreenOff()
        assertEquals(LockState.Unlocking, away.lock.state.value, "the stale screen-off changed nothing")
        runCurrent()
        assertEquals(LockState.Unlocked, away.lock.state.value, "the prompt's unlock counts")
        assertEquals(VaultState.Unlocked, away.vault.state.value, "the prompt's unlock counts")
        assertEquals(1, away.sessions.disposeAllCount, "one lock, the return's")
    }

    @Test
    fun `a screen-off that arrives with the screen on still locks an unlocked app`() = runTest {
        val away = unlocked()
        away.leave()
        away.awake(30.seconds)
        away.comeBack()
        runCurrent()
        away.assertUnlocked("back within the 60 seconds, the device awake (music playing)")
        away.heldScreenOff()
        assertLocked(away, "the held screen-off")
    }
}
