package io.github.johnnycube.poctos.domain.usecase.lock

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import kotlinx.coroutines.CoroutineScope

/**
 * Runs a screen's load, its calls and what it writes into the screen's state as work of the unlocked app. The
 * ViewModels outlive a lock (they belong to the activity), so without this a load that was running at the lock would
 * finish behind the lock screen: its answer would reach the state, and a call that the closing session failed would
 * show as a failure after the unlock. [LockApp] cancels this work before it closes the sessions; while locked, it does
 * not start, and the unlock loads every screen again.
 */
@Inject
class WhileUnlocked(private val sessions: ClusterSessions) {
    suspend operator fun invoke(work: suspend CoroutineScope.() -> Unit) = sessions.whileUnlocked(work)
}
