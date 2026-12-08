package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineWrite
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.ComparableTimeMark

/** Why a ticket may not go out. */
enum class TicketRefusal { USED, EXPIRED, LOCKED, WINDOW_CLOSED }

/**
 * The right to send one write, once, now: the only thing `MachineWrites` takes.
 *
 * Only [WriteWindow.ticket] makes tickets (the constructor is internal to `domain`), and only `SendMachineWrite` asks
 * for one, after the confirmation matched the action's friction. A ticket is bound to its cluster and its write, to the
 * lock epoch and to the window it was confirmed in. [claim] checks all of it at the moment the gateway sends: after any
 * lock or trip to the background since the confirmation, once that window closed (even if a new one is open), after
 * [WriteWindow.TICKET_LIFETIME], and the second time, it hands out nothing. The gateway sends exactly what [claim]
 * returned. A ticket has no `equals` beyond identity, so a copy is not a ticket.
 */
class WriteTicket internal constructor(
    val cluster: ClusterId,
    private val write: MachineWrite,
    private val expiresAt: ComparableTimeMark,
    private val window: WriteWindow,
    private val lockEpoch: Long,
    private val windowSession: Long,
) {
    private val claimed = MutableStateFlow(false)

    /** What the write is about, for the gateway's texts. */
    val action: MachineActionKind get() = write.action.kind

    /** Why it would be refused now, without using it; null when it would go out. */
    internal fun refusal(): TicketRefusal? = when {
        claimed.value -> TicketRefusal.USED
        expiresAt.hasPassedNow() -> TicketRefusal.EXPIRED
        else -> window.refusal(cluster, lockEpoch, windowSession)
    }

    /** The write to send, the first time, in time, and while the lock state and the window are unchanged; else null. */
    fun claim(): MachineWrite? {
        if (!claimed.compareAndSet(expect = false, update = true)) return null
        if (expiresAt.hasPassedNow()) return null
        if (window.refusal(cluster, lockEpoch, windowSession) != null) return null
        return write
    }

    override fun toString(): String = "WriteTicket(${write.action.kind} on ${cluster.value})"
}
