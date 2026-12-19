package io.github.johnnycube.poctos.app.lock

import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.UnlockApp
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** What the shell shows: the lock screen, or the app. */
sealed interface LockState {
    /** [failure] is why the last unlock did not succeed, if it did not. */
    data class Locked(val failure: TalosFailure? = null) : LockState

    data object Unlocking : LockState

    data object Unlocked : LockState
}

/** The events that lock the app, as the platform reports them. Implemented by [AppLock], driven by [LockTriggers]. */
interface LockSignals {
    /** The last activity of the app stopped. */
    fun onBackground()

    /** An activity of the app started again. */
    fun onForeground()

    /** Whether the app is unlocked now. Only then can a screen-off that arrives with the screen on again add a lock. */
    val unlocked: Boolean

    /** Screen off, device locked, a return after the device slept: lock at once. */
    fun lockNow()
}

/**
 * The app lock, the same as pock8s's (docs/spec.md, "Security model").
 *
 * - Starts [LockState.Locked] in every new process, so a cold start and a restore after process death show the lock
 *   screen first; the shell composes nothing else until [state] is [LockState.Unlocked].
 * - Unlocks only through `UnlockApp`, which is the vault's BiometricPrompt with a `CryptoObject`: the lock screen and
 *   the vault cannot disagree.
 * - Locks after [backgroundTimeout] in the background on the monotonic clock that counts deep sleep, checked when the
 *   app returns and by a timer while it is away; at once on screen off and device lock. On Android 14 and newer a
 *   cached app is frozen: then neither the timer nor the screen-off broadcast runs until the app returns. The timer's
 *   overdue message and the check on return lock before the first frame, and so does a return after the device slept
 *   ([LockTriggers]); a screen-off while the device stayed awake (too short for a sleep, or another app held a
 *   wakelock, as music playing does) locks when its held broadcast arrives, a frame or so later.
 *   Until then the key stays in the frozen process's memory.
 * - Going to the background closes every write window at once, before any timeout (spec, "The write window"): a window
 *   opened for one task never waits for the user's return.
 * - On lock, in this order: the state flips synchronously, so the next frame shows the lock screen, and every write
 *   window closes, which voids every ticket confirmed before. Then `LockApp`
 *   cancels the screens' work (`WhileUnlocked`): every request in flight is cancelled, and no answer or failure of one
 *   reaches a screen. [scope] is `Dispatchers.Main.immediate`, so this happens within [lockNow], or right after the
 *   coroutine that called it, before the main looper's next message; if the cleanup of an earlier lock still runs, that
 *   one has done it already. Then it closes every cluster session: the client closes its connections, and the app lets
 *   go of the clients, which alone hold the decrypted client keys. The keys are not overwritten: talos-kmp takes them
 *   as PEM strings and Bouncy Castle keeps its own key objects, neither of which can be wiped, so their memory is freed
 *   by the garbage collector later. Then the vault overwrites its content key with zeros and drops it, and [onLock]
 *   clears what the app copied to the clipboard and revokes the re-authentication proofs not yet used; the write
 *   windows close once more after that, so a proof redeemed before the revoke cannot leave a window open. [onLock]
 *   runs even when `LockApp` throws or the cleanup is cancelled. An unlock waits until that cleanup is done, so a lock never takes
 *   effect after the unlock that followed it.
 *
 * - A lock closes a prompt that is still open, and the lock screen prompts by itself only when [canPrompt] says the
 *   screen is on and the device unlocked, as pock8s's: a prompt asked for as the screen turned off went unseen, failed or
 *   was cancelled at the stop, and used up the lock's one prompt, so the user came back to a failure and no prompt.
 *
 * Call it from the main thread; [scope] runs on the main dispatcher.
 */
class AppLock(
    private val unlockApp: UnlockApp,
    private val lockApp: LockApp,
    vaultState: StateFlow<VaultState>,
    private val timeSource: TimeSource.WithComparableMarks,
    private val scope: CoroutineScope,
    private val writeWindow: WriteWindow,
    private val onLock: suspend () -> Unit,
    val backgroundTimeout: Duration = BACKGROUND_TIMEOUT,
    /**
     * Told when the unlock prompt closed, whatever the outcome, a close by a lock included: the prompt held the window's
     * focus, and a clipboard clear that was refused under it is tried again (`SensitiveClipboard.retryDueClear`).
     */
    private val onPromptClosed: () -> Unit = {},
    /**
     * Whether a prompt now is one the user sees: the screen on and the device's own lock screen not showing
     * ([screenOnAndDeviceUnlocked] on Android), as pock8s's. The screen-off lock composes the lock screen while the window
     * can still hold the focus; a prompt asked for then failed or was cancelled unseen and used up the lock's one prompt.
     */
    private val canPrompt: () -> Boolean = { true },
    /**
     * Runs after every unlock, once the app shows; a lock cancels it. The vault then loses the keys an import that the end
     * of the process cut off left without a cluster (`ClusterStore.removeLeftBehind`).
     */
    private val onUnlocked: suspend () -> Unit = {},
    /** Deletes the vault and the database (`ResetApp`), for [startOver]. */
    private val resetApp: suspend () -> Outcome<Unit> = { Outcome.Failure(TalosFailure.ResetIncomplete) },
    /** Whether the unlocked app may start over now (`MayStartOver`). */
    private val mayStartOver: () -> Boolean = { false },
) : LockSignals {
    private val mutableState = MutableStateFlow<LockState>(LockState.Locked())
    val state: StateFlow<LockState> = mutableState.asStateFlow()

    /** Whether [action], a function of one certain object, is what follows an unlock; for the app's graph test. */
    internal fun runsAfterUnlock(action: suspend () -> Unit): Boolean = onUnlocked == action

    override val unlocked: Boolean get() = mutableState.value == LockState.Unlocked

    /** Bumped by every lock, so an unlock that finishes after a lock does not undo it. */
    private var epoch = 0L

    /** Tells the unlocked period now from every other one of this process (`DatabaseGate`). */
    val unlockedPeriod: Long get() = epoch

    private var autoPromptedEpoch = -1L
    private var backgroundSince: ComparableTimeMark? = null
    private var backgroundTimer: Job? = null

    /** The open prompt, if any. A lock closes it, as pock8s's: a prompt from before the lock must not hold the vault. */
    private var unlockJob: Job? = null

    /** The cleanup of the last lock. An unlock waits for it: the vault's lock must never land after the unlock. */
    private var lockCleanup: Job? = null

    /** A reset that runs. Nothing ends it, and an unlock waits for it: it must not meet a database that is opening. */
    private var reset: Job? = null

    /** Why the last reset did not finish, until an unlock begins. A lock that comes meanwhile does not hide it. */
    private var resetFailure: TalosFailure? = null

    init {
        scope.launch {
            vaultState.collect { vault -> if (vault == VaultState.Locked && mutableState.value == LockState.Unlocked) lockNow() }
        }
    }

    /** Shows the prompt. Ignored while a prompt is already up or the app is unlocked. */
    fun unlock() {
        if (mutableState.value !is LockState.Locked) return
        val started = epoch
        mutableState.value = LockState.Unlocking
        val cleanup = lockCleanup
        // Told by now, if the last one did not finish.
        resetFailure = null
        val resetting = reset
        unlockJob = scope.launch {
            // The vault's unlock holds its mutex through the prompt; a lock still closing sessions would wait behind it,
            // lock the vault right after the fingerprint and ask a second time.
            cleanup?.join()
            resetting?.join()
            // It did not finish, and the lock screen says that now. The next unlock is the user's.
            if (resetFailure != null) return@launch
            val result = try {
                unlockApp(stillWanted = { started == epoch })
            } finally {
                onPromptClosed()
            }
            when {
                started != epoch -> lockApp()
                result is Outcome.Failure -> mutableState.value = LockState.Locked(result.failure)
                else -> {
                    mutableState.value = LockState.Unlocked
                    onUnlocked()
                }
            }
        }
    }

    /**
     * Prompts once per lock when the lock screen's window has the focus (`LockGate`), so a cold start asks at once, but a
     * cancelled prompt is not shown again in a loop: after that the user taps unlock.
     */
    fun unlockOnResume() {
        val current = mutableState.value
        // Not while the screen is off or the device's lock screen covers the app, and before the lock's one prompt is
        // marked as used: the window's focus or the next resume asks again once the user can see it.
        if (!canPrompt()) return
        if (current is LockState.Locked && current.failure == null && autoPromptedEpoch != epoch) {
            autoPromptedEpoch = epoch
            unlock()
        }
    }

    /**
     * Deletes every cluster with its key and the log of the writes, then asks for an unlock, which starts an empty vault.
     * From the lock screen, or from the unlocked app whose database cannot be opened ([mayStartOver]); that one locks first.
     * It runs in [scope], so a rotation or a lock does not cut it off.
     */
    fun startOver() {
        if (mutableState.value == LockState.Unlocking || reset?.isActive == true) return
        if (unlocked) {
            if (!mayStartOver()) return
            lockNow()
        }
        resetFailure = null
        val started = epoch
        // The lock's one prompt of its own is the one below.
        autoPromptedEpoch = epoch
        mutableState.value = LockState.Unlocking
        val cleanup = lockCleanup
        reset = scope.launch {
            cleanup?.join()
            val failure = (resetApp() as? Outcome.Failure)?.failure
            resetFailure = failure
            when {
                failure != null -> mutableState.value = LockState.Locked(failure)
                // A lock that came meanwhile has its own lock screen and its own prompt.
                started == epoch -> {
                    mutableState.value = LockState.Locked()
                    unlock()
                }
            }
        }
    }

    override fun onBackground() {
        writeWindow.closeAll()
        backgroundSince = timeSource.markNow()
        startTimer()
    }

    override fun onForeground() {
        backgroundTimer?.cancel()
        backgroundTimer = null
        val since = backgroundSince ?: return
        backgroundSince = null
        if (since.elapsedNow() >= backgroundTimeout) lockNow()
    }

    private fun startTimer() {
        backgroundTimer?.cancel()
        backgroundTimer = scope.launch {
            delay(backgroundTimeout)
            lockNow()
        }
    }

    override fun lockNow() {
        epoch++
        // A prompt still open (asked for as the screen went off) closes; its close tries a due clear as any other.
        unlockJob?.cancel()
        unlockJob = null
        backgroundTimer?.cancel()
        backgroundTimer = null
        // Locked already: coming back must not lock a second time, which would bump the epoch and undo an unlock.
        backgroundSince = null
        mutableState.value = LockState.Locked(resetFailure)
        writeWindow.closeAll()
        val previous = lockCleanup
        lockCleanup = scope.launch {
            previous?.join()
            try {
                lockApp()
            } finally {
                withContext(NonCancellable) {
                    onLock()
                    // A proof redeemed before onLock revoked it could have opened a window after the first closeAll;
                    // OpenWriteWindow also refuses when the lock came between the prompt and the open.
                    writeWindow.closeAll()
                }
            }
        }
    }

    companion object {
        /** As in pock8s. Not configurable: a setting would need its own authentication and a minimum. */
        val BACKGROUND_TIMEOUT: Duration = 60.seconds
    }
}
