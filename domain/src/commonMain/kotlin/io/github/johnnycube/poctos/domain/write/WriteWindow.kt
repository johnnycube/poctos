package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineWrite
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * One open write window. [session] tells two windows of the same cluster apart, so a ticket confirmed in a window that
 * closed does not carry over into the next one. [expiresAt] is a monotonic mark: changing the device clock does not
 * stretch a window.
 */
class OpenWindow internal constructor(val session: Long, val expiresAt: ComparableTimeMark) {
    fun remaining(): Duration = (-expiresAt.elapsedNow()).coerceAtLeast(Duration.ZERO)

    val isExpired: Boolean get() = expiresAt.hasPassedNow()
}

/**
 * The write windows, one per cluster (owner question 1), as pock8s's. Every cluster counts as production, so every write
 * needs its cluster's window open (spec, "The write window").
 *
 * Only [OpenWriteWindow] opens one, with a proof of a fresh authentication: [open] is internal, and no feature can reach
 * it. Closing is always allowed. Only this class mints [WriteTicket]s ([ticket]), and only for an open window.
 *
 * The app passes a time source on `elapsedRealtimeNanos`, which counts deep sleep. Every window closes when the app goes
 * to the background or locks ([closeAll]), so it cannot stretch in use either. The state sits in [MutableStateFlow]s
 * and changes atomically, so any thread may call it.
 */
class WriteWindow(
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    val duration: Duration = WriteDecisions.WINDOW_DURATION,
    private val ticketLifetime: Duration = TICKET_LIFETIME,
) {
    private val open = MutableStateFlow<Map<ClusterId, OpenWindow>>(emptyMap())
    private val sessions = MutableStateFlow(0L)
    private val epoch = MutableStateFlow(0L)

    /** Windows opened and not closed. One that ran out stays until the next read notices, so check [OpenWindow.isExpired]. */
    val windows: StateFlow<Map<ClusterId, OpenWindow>> = open.asStateFlow()

    /** Moves on every [closeAll]: a ticket confirmed before the app locked or went to the background is never sent after. */
    internal val lockEpoch: Long get() = epoch.value

    /**
     * Opens a window on [cluster] unless the app locked or went to the background since [epoch] was read: a proof given
     * before that must not open a window after it. Null then.
     */
    internal fun open(cluster: ClusterId, epoch: Long): OpenWindow? {
        if (lockEpoch != epoch) return null
        val window = OpenWindow(sessions.incrementAndGet(), timeSource.markNow() + duration)
        open.update { it + (cluster to window) }
        // closeAll() moves the epoch before it clears the map: if it ran between the check and the update, undo.
        if (lockEpoch != epoch) {
            open.update { windows -> if (windows[cluster] === window) windows - cluster else windows }
            return null
        }
        return window
    }

    /**
     * The ticket for [write] on [cluster], bound to the window open now and to the lock epoch; null without an open
     * window. Called once per confirmation, by `SendMachineWrite` alone.
     */
    internal fun ticket(cluster: ClusterId, write: MachineWrite): WriteTicket? {
        val window = current(cluster) ?: return null
        return WriteTicket(cluster, write, timeSource.markNow() + ticketLifetime, this, lockEpoch, window.session)
    }

    /** Why a ticket of [epoch] and window [session] may not go out now, or null when it may. */
    internal fun refusal(cluster: ClusterId, epoch: Long, session: Long): TicketRefusal? = when {
        lockEpoch != epoch -> TicketRefusal.LOCKED
        current(cluster)?.session != session -> TicketRefusal.WINDOW_CLOSED
        else -> null
    }

    fun close(cluster: ClusterId) {
        open.update { it - cluster }
    }

    /** The app went to the background or locks: every window closes, and every ticket confirmed before is void. */
    fun closeAll() {
        epoch.update { it + 1 }
        open.value = emptyMap()
    }

    fun remaining(cluster: ClusterId): Duration = current(cluster)?.remaining() ?: Duration.ZERO

    fun isOpen(cluster: ClusterId): Boolean = current(cluster) != null

    /** The window open now, or null. Drops one that ran out. */
    internal fun current(cluster: ClusterId): OpenWindow? {
        val window = open.value[cluster] ?: return null
        if (!window.isExpired) return window
        open.update { windows -> if (windows[cluster] === window) windows - cluster else windows }
        return null
    }

    private fun MutableStateFlow<Long>.incrementAndGet(): Long {
        while (true) {
            val before = value
            if (compareAndSet(before, before + 1)) return before + 1
        }
    }

    companion object {
        /** Long enough to send right after the confirmation, too short to keep a ticket for later. */
        val TICKET_LIFETIME: Duration = 15.seconds
    }
}
