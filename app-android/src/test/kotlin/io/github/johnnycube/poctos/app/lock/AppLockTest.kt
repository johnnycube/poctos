package io.github.johnnycube.poctos.app.lock

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.UnlockApp
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class AppLockTest {
    private val time = TestTime()
    private val vault = FakeCredentialVault(unlocked = false)
    private val sessions = FakeClusterSessions()
    private var onLockCalls = 0
    private var promptsClosed = 0
    private val reauth = FakeReauth()
    private val clusters = FakeClusterRepository(listOf(Fixtures.cluster(id = "lab"), Fixtures.cluster(id = "late")))
    private val authority = TestWriteAuthority(time, verifier = reauth, clusters = clusters)
    private val writeWindow = authority.window

    /** Opens a window as the app does: a proof from the prompt, redeemed by OpenWriteWindow. */
    private suspend fun openWindow(cluster: String) {
        val id = ClusterId(cluster)
        val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(id)) as Outcome.Success).value
        authority.openWriteWindow(id, proof)
    }

    private var resets = 0
    private var mayStartOver = true
    private var resetGate: CompletableDeferred<Unit>? = null
    private var resetResult: Outcome<Unit> = Outcome.Success(Unit)

    private fun TestScope.appLock(onUnlocked: suspend () -> Unit = {}, onLock: suspend () -> Unit = { onLockCalls++ }) = AppLock(
        unlockApp = UnlockApp(vault, sessions),
        lockApp = LockApp(sessions, vault, writeWindow),
        vaultState = vault.state,
        timeSource = time,
        scope = backgroundScope,
        writeWindow = writeWindow,
        onLock = onLock,
        onPromptClosed = { promptsClosed++ },
        onUnlocked = onUnlocked,
        resetApp = {
            resets++
            resetGate?.await()
            resetResult
        },
        mayStartOver = { mayStartOver },
    )

    private fun TestScope.unlocked(): AppLock = appLock().also {
        it.unlock()
        runCurrent()
        assertEquals(LockState.Unlocked, it.state.value)
    }

    @Test
    fun `every new process starts locked`() = runTest {
        assertEquals(LockState.Locked(), appLock().state.value)
    }

    @Test
    fun `unlocking goes through the vault and reports why it failed`() = runTest {
        val lock = appLock()
        vault.unlockResult = Outcome.Failure(TalosFailure.AuthenticationCancelled)
        lock.unlock()
        runCurrent()
        assertEquals(LockState.Locked(TalosFailure.AuthenticationCancelled), lock.state.value)

        vault.unlockResult = Outcome.Success(Unit)
        lock.unlock()
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)
        assertEquals(VaultState.Unlocked, vault.state.value)
    }

    /**
     * The unlock prompt holds the window's focus, and a clipboard clear refused under it is tried
     * again when it closes, whatever the outcome: unlocked, cancelled, failed, or closed by a lock.
     */
    @Test
    fun `every close of the unlock prompt is told`() = runTest {
        val lock = appLock()
        vault.unlockResult = Outcome.Failure(TalosFailure.AuthenticationCancelled)
        lock.unlock()
        runCurrent()
        assertEquals(1, promptsClosed, "cancelled")

        vault.unlockResult = Outcome.Failure(TalosFailure.VaultKeyInvalidated)
        lock.unlock()
        runCurrent()
        assertEquals(2, promptsClosed, "failed")

        vault.unlockResult = Outcome.Success(Unit)
        lock.unlock()
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)
        assertEquals(3, promptsClosed, "unlocked")
    }

    @Test
    fun `a lock closes a prompt that is still open, and the close is told`() = runTest {
        var promptOpen = false
        var cancelled = false
        val waiting = object : CredentialVault by vault {
            override suspend fun unlock(): Outcome<Unit> {
                promptOpen = true
                try {
                    awaitCancellation()
                } finally {
                    promptOpen = false
                    cancelled = true
                }
            }
        }
        val lock = AppLock(
            UnlockApp(waiting, sessions),
            LockApp(sessions, vault, writeWindow),
            vault.state,
            time,
            backgroundScope,
            writeWindow,
            onLock = {},
            onPromptClosed = { promptsClosed++ },
        )
        lock.unlock()
        runCurrent()
        assertTrue(promptOpen)
        assertEquals(0, promptsClosed, "still up")

        lock.lockNow()
        runCurrent()

        assertTrue(cancelled, "pock8s's rule: a prompt from before the lock must not stay open, holding the vault")
        assertEquals(1, promptsClosed)
        assertEquals(LockState.Locked(), lock.state.value)
    }

    /**
     * The screen-off lock composes the lock screen while the window may still have the focus, and
     * the gate asks at once. A prompt then went unseen and used up the lock's one prompt; now nothing is asked and the
     * prompt comes on the return, once.
     */
    @Test
    fun `the lock screen does not prompt while the screen is off, and keeps the lock's prompt for the return`() = runTest {
        var prompts = 0
        val counting = object : CredentialVault by vault {
            override suspend fun unlock(): Outcome<Unit> {
                prompts++
                return vault.unlock()
            }
        }
        var screenOn = true
        val lock = AppLock(
            UnlockApp(counting, sessions),
            LockApp(sessions, vault, writeWindow),
            vault.state,
            time,
            backgroundScope,
            writeWindow,
            onLock = {},
            canPrompt = { screenOn },
        )
        lock.unlockOnResume()
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)

        screenOn = false
        lock.lockNow()
        lock.unlockOnResume()
        lock.unlockOnResume()
        runCurrent()
        assertEquals(1, prompts, "nothing asked with the screen off")
        assertEquals(LockState.Locked(), lock.state.value, "no failure text either")

        screenOn = true
        lock.unlockOnResume()
        lock.unlockOnResume()
        runCurrent()
        assertEquals(2, prompts, "exactly one prompt on the return")
        assertEquals(LockState.Unlocked, lock.state.value)
    }

    /** A vault that throws out of its prompt still counts as a close: the clipboard is told before the failure goes on. */
    @Test
    fun `a prompt that ends in an exception is told`() = runTest {
        val throwing = object : CredentialVault by vault {
            override suspend fun unlock(): Outcome<Unit> = throw IllegalStateException("prompt host gone")
        }
        val failures = mutableListOf<Throwable>()
        val scope = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob() + CoroutineExceptionHandler { _, e -> failures += e })
        val lock = AppLock(
            UnlockApp(throwing, sessions),
            LockApp(sessions, vault, writeWindow),
            vault.state,
            time,
            scope,
            writeWindow,
            onLock = {},
            onPromptClosed = { promptsClosed++ },
        )
        lock.unlock()
        runCurrent()
        assertEquals(1, promptsClosed)
        assertEquals(1, failures.size)
    }

    /**
     * The write window's prompt is work of the unlocked app. A lock closes it before the clipboard's clear runs
     * (`onLock`), and the next unlock prompt comes after both: the order the clear at the window's focus depends on.
     */
    @Test
    fun `a lock closes the re-authentication prompt, then clears, then the unlock may ask`() = runTest {
        val order = mutableListOf<String>()
        val prompting = object : CredentialVault by vault {
            override suspend fun unlock(): Outcome<Unit> {
                order += "unlock prompt"
                return vault.unlock()
            }
        }
        val lock = AppLock(
            UnlockApp(prompting, sessions),
            LockApp(sessions, vault, writeWindow),
            vault.state,
            time,
            backgroundScope,
            writeWindow,
            onLock = { order += "clear" },
        )
        lock.unlock()
        runCurrent()
        backgroundScope.launch {
            sessions.whileUnlocked {
                // As BiometricPromptAuthenticator: the system's prompt is told within the cancellation itself.
                suspendCancellableCoroutine<Unit> { prompt -> prompt.invokeOnCancellation { order += "prompt closed" } }
            }
        }
        runCurrent()
        lock.lockNow()
        lock.unlock()
        runCurrent()
        assertEquals(listOf("unlock prompt", "prompt closed", "clear", "unlock prompt"), order)
    }

    /** The vault is swept once the app shows, after every unlock and after no other end of the prompt. */
    @Test
    fun `every unlock and nothing else runs what follows it`() = runTest {
        val seen = mutableListOf<LockState>()
        lateinit var lock: AppLock
        lock = AppLock(
            UnlockApp(vault, sessions),
            LockApp(sessions, vault, writeWindow),
            vault.state,
            time,
            backgroundScope,
            writeWindow,
            onLock = {},
            onUnlocked = { seen += lock.state.value },
        )
        vault.unlockResult = Outcome.Failure(TalosFailure.AuthenticationCancelled)
        lock.unlock()
        runCurrent()
        assertEquals(emptyList(), seen)
        vault.unlockResult = Outcome.Success(Unit)
        repeat(2) {
            lock.unlock()
            runCurrent()
            lock.lockNow()
            runCurrent()
        }
        assertEquals(listOf<LockState>(LockState.Unlocked, LockState.Unlocked), seen)
    }

    @Test
    fun `a short trip to the background keeps the app unlocked`() = runTest {
        val lock = unlocked()
        lock.onBackground()
        time.advanceBy(59.seconds)
        advanceTimeBy(59.seconds)
        lock.onForeground()
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)
        advanceTimeBy(10.seconds)
        assertEquals(LockState.Unlocked, lock.state.value, "the timer stops when the app returns")
    }

    @Test
    fun `60 seconds in the background lock when the app returns, even if the timer never ran`() = runTest {
        val lock = unlocked()
        lock.onBackground()
        // The process was frozen: the coroutine timer did not fire, but the monotonic clock moved on.
        time.advanceBy(60.seconds)
        lock.onForeground()
        assertEquals(LockState.Locked(), lock.state.value, "locked before the next frame")
        runCurrent()
        assertEquals(VaultState.Locked, vault.state.value)
        assertEquals(1, sessions.disposeAllCount)
    }

    @Test
    fun `the timer locks while the app stays in the background`() = runTest {
        val lock = unlocked()
        lock.onBackground()
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(LockState.Locked(), lock.state.value)
        assertEquals(VaultState.Locked, vault.state.value)
    }

    /** Once reported: a login that took over a minute in the browser was lost to the lock. */
    @Test
    fun `nothing reopens a session until the unlock`() = runTest {
        val lock = unlocked()
        lock.lockNow()
        runCurrent()
        assertTrue(sessions.suspended)
        lock.unlock()
        runCurrent()
        assertEquals(false, sessions.suspended)
    }

    @Test
    fun `locking closes the sessions, the vault and the clipboard`() = runTest {
        val lock = unlocked()
        val prod = ClusterId("prod")
        sessions.open(prod)
        val session = sessions.session(prod)

        lock.lockNow()
        runCurrent()

        assertTrue(session.closed)
        assertEquals(VaultState.Locked, vault.state.value)
        assertEquals(1, onLockCalls)
    }

    /**
     * The lock's state flips at once, and on the main thread (here: a dispatcher that runs at once, as
     * `Dispatchers.Main.immediate`) the cancellation of the screens' work happens in the same call, before the next
     * frame: the request is cancelled before its session closes, and its caller never gets an answer.
     */
    @Test
    fun `a lock cancels the requests in flight before it closes their session`() = runTest {
        val immediate = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val lock =
            AppLock(
                UnlockApp(
                    vault,
                    sessions,
                ),
                LockApp(sessions, vault, TestWriteAuthority().window),
                vault.state,
                time,
                immediate,
                TestWriteAuthority().window,
                {
                },
            )
        lock.unlock()
        assertEquals(LockState.Unlocked, lock.state.value)
        val prod = ClusterId("prod")
        val session = sessions.session(prod).apply { hold() }
        var answer: Outcome<*>? = null
        val load = backgroundScope.launch {
            sessions.whileUnlocked { answer = (sessions.open(prod) as Outcome.Success).value.version(null) }
        }
        runCurrent()
        assertEquals(1, session.inFlight)

        lock.lockNow()
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.VERSION to null), session.cancelled)
        assertEquals(0, session.inFlightAtClose, "the request ended before its session closed")
        assertTrue(session.closed)
        runCurrent()
        assertTrue(load.isCompleted)
        assertNull(answer)

        lock.unlock()
        var loads = 0
        sessions.whileUnlocked { loads++ }
        assertEquals(1, loads, "after the unlock the screens load again")
    }

    @Test
    fun `an unlock that finishes after a lock does not unlock the app`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val slowVault = object : CredentialVault by vault {
            override suspend fun unlock(): Outcome<Unit> {
                gate.await()
                return vault.unlock()
            }
        }
        val lock =
            AppLock(
                UnlockApp(
                    slowVault,
                    sessions,
                ),
                LockApp(sessions, vault, TestWriteAuthority().window),
                vault.state,
                time,
                backgroundScope,
                TestWriteAuthority().window,
                {
                },
            )
        lock.unlock()
        runCurrent()
        assertEquals(LockState.Unlocking, lock.state.value)
        lock.lockNow()
        gate.complete(Unit)
        runCurrent()
        assertEquals(LockState.Locked(), lock.state.value)
        assertEquals(VaultState.Locked, vault.state.value)
        assertEquals(0, sessions.resumeCount, "the sessions never opened again, not even for a moment")
        assertEquals(0L, sessions.revision.value, "and no screen was told to load")
    }

    /**
     * A lock that is still closing the cluster sessions when the user unlocks must not lock the vault after the unlock:
     * the real vault's lock waits behind the prompt on its mutex, locked the vault right after the fingerprint, and the
     * lock screen asked a second time.
     */
    @Test
    fun `an unlock that starts while a lock is still closing sessions stays unlocked`() = runTest {
        val disposing = CompletableDeferred<Unit>()
        val slowSessions = object : ClusterSessions by sessions {
            override suspend fun disposeAll() {
                disposing.await()
                sessions.disposeAll()
            }
        }
        var prompts = 0
        val counting = object : CredentialVault by vault {
            override suspend fun unlock(): Outcome<Unit> {
                prompts++
                return vault.unlock()
            }
        }
        val lock =
            AppLock(
                UnlockApp(
                    counting,
                    slowSessions,
                ),
                LockApp(slowSessions, vault, TestWriteAuthority().window),
                vault.state,
                time,
                backgroundScope,
                TestWriteAuthority().window,
                {
                },
            )
        lock.unlock()
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)

        lock.lockNow()
        runCurrent()
        lock.unlockOnResume()
        runCurrent()
        disposing.complete(Unit)
        runCurrent()
        lock.unlockOnResume()
        runCurrent()

        assertEquals(LockState.Unlocked, lock.state.value)
        assertEquals(VaultState.Unlocked, vault.state.value)
        assertEquals(2, prompts, "one prompt to open the app, one after the lock")
    }

    /** A lock while the app was away is enough: coming back after the timeout must not lock a second time. */
    @Test
    fun `coming back after a lock in the background does not lock again`() = runTest {
        var locks = 0
        val lock = AppLock(
            UnlockApp(vault, sessions),
            LockApp(sessions, vault, TestWriteAuthority().window),
            vault.state,
            time,
            backgroundScope,
            TestWriteAuthority().window,
            onLock = { locks++ },
        )
        lock.unlock()
        runCurrent()
        lock.onBackground()
        lock.lockNow()
        runCurrent()
        time.advanceBy(2.minutes)
        lock.onForeground()
        runCurrent()
        assertEquals(1, locks)
    }

    @Test
    fun `the lock screen prompts by itself once per lock`() = runTest {
        var attempts = 0
        val counting = object : CredentialVault by vault {
            override suspend fun unlock(): Outcome<Unit> {
                attempts++
                return vault.unlock()
            }
        }
        val lock =
            AppLock(
                UnlockApp(
                    counting,
                    sessions,
                ),
                LockApp(sessions, vault, TestWriteAuthority().window),
                vault.state,
                time,
                backgroundScope,
                TestWriteAuthority().window,
                {
                },
            )
        vault.unlockResult = Outcome.Failure(TalosFailure.AuthenticationCancelled)
        lock.unlockOnResume()
        runCurrent()
        assertEquals(LockState.Locked(TalosFailure.AuthenticationCancelled), lock.state.value)
        lock.unlockOnResume()
        runCurrent()
        assertEquals(1, attempts, "a cancelled prompt is not shown again by itself")

        lock.lockNow()
        vault.unlockResult = Outcome.Success(Unit)
        lock.unlockOnResume()
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)
    }

    @Test
    fun `a vault that locks by itself locks the app`() = runTest {
        val lock = unlocked()
        vault.lock()
        runCurrent()
        assertEquals(LockState.Locked(), lock.state.value)
    }

    @Test
    fun `the background closes every write window at once`() = runTest {
        val lock = unlocked()
        openWindow("lab")
        assertTrue(writeWindow.windows.value.isNotEmpty())
        lock.onBackground()
        assertTrue(writeWindow.windows.value.isEmpty())
        assertEquals(LockState.Unlocked, lock.state.value, "the app itself stays unlocked for its timeout")
    }

    @Test
    fun `a lock closes every write window before the next frame and again after the proofs are revoked`() = runTest {
        var reopened = false
        val lock = appLock(onLock = {
            // A proof redeemed in the moment before the revoke opens a window: the second close catches it.
            openWindow("late")
            reopened = true
        })
        lock.unlock()
        runCurrent()
        openWindow("lab")
        lock.lockNow()
        assertTrue(writeWindow.windows.value.isEmpty(), "closed synchronously")
        runCurrent()
        assertTrue(reopened)
        assertTrue(writeWindow.windows.value.isEmpty())
    }

    @Test
    fun `starting over from the lock screen resets once and then asks for an unlock`() = runTest {
        val lock = appLock()
        vault.unlockResult = Outcome.Failure(TalosFailure.VaultKeyInvalidated)
        lock.unlock()
        runCurrent()
        vault.unlockResult = Outcome.Success(Unit)
        val gate = CompletableDeferred<Unit>().also { resetGate = it }
        lock.startOver()
        lock.startOver()
        lock.unlock()
        runCurrent()
        assertEquals(LockState.Unlocking, lock.state.value)
        assertEquals(1, resets)
        assertEquals(1, promptsClosed, "no prompt while it runs")
        gate.complete(Unit)
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)
        assertEquals(1, resets)
    }

    /** Behind a database that does not open the sweep after the unlock waits, and it holds what the reset needs. */
    @Test
    fun `starting over from the unlocked app locks first and ends what ran after the unlock`() = runTest {
        var sweeping = false
        val lock = appLock(onUnlocked = {
            sweeping = true
            try {
                awaitCancellation()
            } finally {
                sweeping = false
            }
        })
        lock.unlock()
        runCurrent()
        assertTrue(sweeping)
        val gate = CompletableDeferred<Unit>().also { resetGate = it }
        lock.startOver()
        runCurrent()
        assertEquals(false, sweeping)
        assertEquals(1, resets)
        assertTrue(sessions.suspended)
        assertEquals(LockState.Unlocking, lock.state.value)
        gate.complete(Unit)
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)
    }

    /** A yes to a question that stood there while the database was tried again, and opened. */
    @Test
    fun `the unlocked app starts over only while its database is broken`() = runTest {
        val lock = unlocked()
        mayStartOver = false
        lock.startOver()
        runCurrent()
        assertEquals(0, resets)
        assertEquals(LockState.Unlocked, lock.state.value)
    }

    @Test
    fun `a reset that did not finish is told also after a lock that came meanwhile`() = runTest {
        val lock = appLock()
        for (asksMeanwhile in listOf(false, true)) {
            val gate = CompletableDeferred<Unit>().also { resetGate = it }
            resetResult = Outcome.Failure(TalosFailure.ResetIncomplete)
            lock.startOver()
            runCurrent()
            lock.lockNow()
            if (asksMeanwhile) lock.unlockOnResume()
            runCurrent()
            val prompts = promptsClosed
            gate.complete(Unit)
            runCurrent()
            assertEquals(LockState.Locked(TalosFailure.ResetIncomplete), lock.state.value, "asks: $asksMeanwhile")
            // The screen goes off and the phone locks: two more locks, and it is still not read.
            lock.lockNow()
            lock.unlockOnResume()
            runCurrent()
            assertEquals(LockState.Locked(TalosFailure.ResetIncomplete), lock.state.value, "asks: $asksMeanwhile")
            assertEquals(prompts, promptsClosed)
        }
        lock.unlock()
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)
        lock.lockNow()
        assertEquals(LockState.Locked(), lock.state.value)
    }

    @Test
    fun `a reset that did not finish is told, and can be asked for again`() = runTest {
        val lock = appLock()
        resetResult = Outcome.Failure(TalosFailure.ResetIncomplete)
        lock.startOver()
        runCurrent()
        assertEquals(LockState.Locked(TalosFailure.ResetIncomplete), lock.state.value)
        resetResult = Outcome.Success(Unit)
        lock.startOver()
        runCurrent()
        assertEquals(2, resets)
        assertEquals(LockState.Unlocked, lock.state.value)
    }

    @Test
    fun `a lock during the reset does not end it, and the next unlock waits for it`() = runTest {
        val lock = appLock()
        val gate = CompletableDeferred<Unit>().also { resetGate = it }
        lock.startOver()
        runCurrent()
        lock.lockNow()
        runCurrent()
        assertEquals(LockState.Locked(), lock.state.value)
        lock.startOver()
        lock.unlock()
        runCurrent()
        assertEquals(1, resets)
        assertEquals(LockState.Unlocking, lock.state.value)
        assertEquals(VaultState.Locked, vault.state.value)
        gate.complete(Unit)
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)
    }
}
