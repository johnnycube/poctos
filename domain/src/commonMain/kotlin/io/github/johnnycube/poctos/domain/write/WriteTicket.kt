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
 * Only [WriteWindow.ticket] makes tickets, and only `SendMachineWrite` asks for one. The window checks the role and that
 * the confirmation matches the action's friction itself, from its own repository, and mints with itself as the issuer.
 * The guarantee is that issuer: the write channel sends a ticket only when the window the app's graph gave it, the
 * app's one write authority, issued it ([issuedBy], then [takeSend]), so a ticket of any other window (a second
 * authority that a test, a breach or Metro's generated factory built) is refused there. The ticket carries where its
 * write may go ([server]), and the channel sends on no client of another cluster. The private constructor and the factory internal to `domain` are defence
 * in depth: an internal constructor alone would not do, because another module calls one through a type alias without
 * a diagnostic (review of 9 December 2026). A ticket is bound to its cluster and its write, to the
 * lock epoch and to the window it was confirmed in. [claim] checks all of it at the moment the gateway sends: after any
 * lock or trip to the background since the confirmation, once that window closed (even if a new one is open), after
 * [WriteWindow.TICKET_LIFETIME], and the second time, it hands out nothing. The gateway sends exactly what [claim]
 * returned. A ticket has no `equals` beyond identity, so a copy is not a ticket.
 */
class WriteTicket private constructor(
    val cluster: ClusterId,
    private val write: MachineWrite,
    private val expiresAt: ComparableTimeMark,
    /** The window that minted this ticket: the app's one write authority, or a second one that only a test builds. */
    private val authority: WriteWindow,
    private val lockEpoch: Long,
    private val windowSession: Long,
    /** Where the write may go: the cluster's endpoints and CA as the window read them when it minted this ticket. */
    val server: ConfirmedServer,
) {
    private val claimed = MutableStateFlow(false)

    /** Set when [takeSend] handed out the write; [stillAllowed] is false before. */
    private val handedOut = MutableStateFlow(false)

    /** What the write is about, for the gateway's texts. */
    val action: MachineActionKind get() = write.action.kind

    /** Why it would be refused now, without using it; null when it would go out. */
    internal fun refusal(): TicketRefusal? = when {
        claimed.value -> TicketRefusal.USED
        expiresAt.hasPassedNow() -> TicketRefusal.EXPIRED
        else -> authority.refusal(cluster, lockEpoch, windowSession)
    }

    /**
     * The write to send, the first time, in time, while the lock state and the window are unchanged, and only to a
     * gateway of the [authority] that minted the ticket; else null. The gateway passes the window the app's graph gave
     * it, so a ticket of a second window is spent unused there, as one for another cluster is.
     */
    fun claim(authority: WriteWindow): MachineWrite? {
        if (!issuedBy(authority)) {
            claimed.value = true
            return null
        }
        return takeSend()
    }

    /**
     * The write channel's way in (M4-5 step A2): the write to send, the first time, in time, while the lock state and the
     * window are unchanged; else null. The channel asks [issuedBy] of the graph's window first, then takes the write
     * here, then compares its client with [server] and asks [stillAllowed] right before the call.
     */
    fun takeSend(): MachineWrite? {
        if (!claimed.compareAndSet(expect = false, update = true)) return null
        if (expiresAt.hasPassedNow()) return null
        if (authority.refusal(cluster, lockEpoch, windowSession) != null) return null
        handedOut.value = true
        return write
    }

    /**
     * Whether the write [takeSend] handed out may still go out now: the same expiry, lock epoch and window, without
     * taking it again. The channel asks it right before the call, after it got its client.
     */
    fun stillAllowed(): Boolean =
        handedOut.value && !expiresAt.hasPassedNow() && authority.refusal(cluster, lockEpoch, windowSession) == null

    /** Whether [window] minted this ticket, by identity: the gateway asks it of the window the app's graph gave it. */
    fun issuedBy(window: WriteWindow): Boolean = authority === window

    /** [claim] with the ticket's own authority: for the fakes of `domain-testing`, which stand in for the gateway. */
    @SecondWriteAuthority
    fun claimForTests(): MachineWrite? = claim(authority)

    override fun toString(): String = "WriteTicket(${write.action.kind} on ${cluster.value})"

    internal companion object {
        /**
         * A ticket issued by the receiver, the window that mints it: the issuer is no parameter a caller could fill in.
         * Only [WriteWindow] calls this (`WriteGateArchitectureTest`).
         */
        fun WriteWindow.issueTicket(
            cluster: ClusterId,
            write: MachineWrite,
            expiresAt: ComparableTimeMark,
            lockEpoch: Long,
            windowSession: Long,
            server: ConfirmedServer,
        ): WriteTicket = WriteTicket(cluster, write, expiresAt, authority = this, lockEpoch, windowSession, server)
    }
}
