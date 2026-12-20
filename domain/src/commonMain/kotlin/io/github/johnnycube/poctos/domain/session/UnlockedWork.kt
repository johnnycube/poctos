package io.github.johnnycube.poctos.domain.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The work that screens run between an unlock and the next lock: loads, their calls, and the statuses of their rows.
 * [end] cancels all of it within the call, before anything else of the lock happens, so a call that would answer after
 * the lock cannot resume its caller any more (a cancelled coroutine never resumes with a value), and nothing it brings
 * reaches a screen. The cancellation reaches each call in the gateway too, which ends it on the wire, so the sessions
 * close after their calls are gone: a closing session does not fail a call that a screen would then show as a failure.
 *
 * [unlocked] says whether it starts with a period open. The app starts locked in every process, so the registry starts
 * without one, and the first unlock begins it; the fakes of screen tests start with one, as an unlocked app.
 */
class UnlockedWork(unlocked: Boolean) {
    private val period = MutableStateFlow(Job().apply { if (!unlocked) cancel() })

    /** The lock: cancels every [run] in progress at once, and every later one until [begin]. */
    fun end() {
        period.value.cancel()
    }

    /** The unlock: a new period. */
    fun begin() {
        if (!period.value.isActive) period.value = Job()
    }

    /**
     * Runs [work] in the current period and returns when it is done or a lock cancelled it; while locked, [work] does
     * not start. The caller's own cancellation goes on as usual.
     */
    suspend fun run(work: suspend CoroutineScope.() -> Unit) {
        val current = period.value
        if (!current.isActive) return
        // detekt: the caller's cancellation goes on, and so does any other but the lock's, which ended this period.
        @Suppress("SuspendFunSwallowedCancellation")
        try {
            coroutineScope {
                // Called by end() itself, on its thread, so the cancellation is in place when end() returns.
                val onEnd = current.invokeOnCompletion { cancel(LockedException()) }
                try {
                    work()
                } finally {
                    onEnd.dispose()
                }
            }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (current.isActive) throw e
        }
    }

    /** Why the work of a period stopped: the app locked. Not a failure, and never shown. */
    private class LockedException : CancellationException("the app locked")
}
