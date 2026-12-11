package io.github.johnnycube.poctos.domain.usecase.write

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.NodeIdentity
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.model.allows
import io.github.johnnycube.poctos.domain.port.ActionLog
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.IdGenerator
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.Minted
import io.github.johnnycube.poctos.domain.write.SecondWriteAuthority
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.TicketRefusal
import io.github.johnnycube.poctos.domain.write.WriteDecisions
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * The one way a write reaches a machine (spec, "Sending").
 *
 * 1. Loads the cluster itself: a screen names it, never hands in its roles. Checks the role, that [Confirmation] answers
 *    the action's friction, and that it names the attempt of a previous write to this machine whose outcome is unknown.
 * 2. Asks the window for a [WriteTicket], bound to the lock epoch and to the window open now. No window, no ticket. The
 *    window, the app's one write authority, checks the role and the friction again from its own repository and spends
 *    the confirmation, so a second copy of this use case on another repository gets nothing weaker.
 * 3. Opens the session and asks the node again what it is, as [PlanMachineWrite] did: minutes may have passed since,
 *    and the address may belong to another machine now. A node that names another machine, or cannot say, gets
 *    nothing. A control plane node is judged again as the plan judged it ([EtcdRisk]): a member may have gone down
 *    since, and a write that etcd's quorum or the only control plane node would not survive is not sent (Q67). A
 *    cancel up to here sends nothing and logs it.
 * 4. Without interruption: checks the ticket, writes the started row, hands the ticket to the session's `MachineWrites`,
 *    which claims it and sends, and writes the outcome row. The send is bounded by [SEND_BOUND], longer than the
 *    library's own wait, and ends when its session closes, as at a lock: either is [WriteResult.Unknown], logged. So the step
 *    always ends, and a cancel or a lock cannot leave a sent write without its outcome row.
 *
 * Nothing is repeated, whatever the result. A confirmation that does not match is not an action and is not logged.
 */
@Inject
class SendMachineWrite private constructor(
    private val clusters: ClusterRepository,
    private val sessions: ClusterSessions,
    private val window: WriteWindow,
    private val log: ActionLog,
    private val seen: SeenLeaving,
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    /**
     * Whether this use case confirms in [window], by identity: for the app's graph test, which asks it of the graph's one
     * window, the window the write channel sends for (M4-5, spec 8.2).
     */
    fun confirmsWith(window: WriteWindow): Boolean = this.window === window

    suspend operator fun invoke(cluster: ClusterId, target: WriteTarget, action: MachineAction, confirmation: Confirmation): WriteResult {
        val config = clusters.find(cluster) ?: return WriteResult.NotSent(NotSentReason.SESSION, TalosFailure.UnknownCluster(cluster))
        if (!config.identity.roles.allows(action.kind)) return WriteResult.NotSent(NotSentReason.NOT_ALLOWED)
        val friction = WriteDecisions.friction(action.kind, target, config, clusters.observeAll().first())
        if (!confirmation.answers(friction)) return WriteResult.NotSent(NotSentReason.NOT_CONFIRMED)
        val previous = LastWrite.of(log.observeLatestSent(cluster, target.node).first())
        if (previous?.unknown == true && confirmation.acknowledgedUnknown != previous.attempt) {
            confirmation.spend()
            return WriteResult.NotSent(NotSentReason.NOT_CONFIRMED)
        }
        val ticket = when (val minted = window.ticket(cluster, target, action, confirmation)) {
            is Minted.Issued -> minted.ticket
            is Minted.Denied -> return WriteResult.NotSent(minted.reason, minted.failure)
        }
        val record = Record(config, target, action, ids.newId())

        val session = try {
            val session = when (val opened = sessions.open(cluster)) {
                is Outcome.Success -> opened.value
                is Outcome.Failure -> return withContext(NonCancellable) {
                    record.append(ActionOutcome.NOT_SENT, "SESSION_${detailOf(opened.failure)}")
                    WriteResult.NotSent(NotSentReason.SESSION, opened.failure)
                }
            }
            when (val identity = session.identity(target.node)) {
                is Outcome.Failure -> return withContext(NonCancellable) {
                    record.append(ActionOutcome.NOT_SENT, "${NotSentReason.UNVERIFIED.name}_${detailOf(identity.failure)}")
                    WriteResult.NotSent(NotSentReason.UNVERIFIED, identity.failure)
                }
                is Outcome.Success -> if (!target.isWhat(identity.value)) {
                    return withContext(NonCancellable) {
                        record.append(ActionOutcome.NOT_SENT, NotSentReason.OTHER_MACHINE.name)
                        WriteResult.NotSent(NotSentReason.OTHER_MACHINE)
                    }
                }
            }
            if (target.controlPlane && EtcdRisk.of(session, target, log, seen, EtcdRisk.entriesOf(clusters, config), clock.now()).refused) {
                return withContext(NonCancellable) {
                    record.append(ActionOutcome.NOT_SENT, NotSentReason.ETCD_QUORUM.name)
                    WriteResult.NotSent(NotSentReason.ETCD_QUORUM)
                }
            }
            session
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { record.append(ActionOutcome.NOT_SENT, NotSentReason.CANCELLED.name) }
            throw cancelled
        }

        return withContext(NonCancellable) {
            ticket.refusal()?.let { refusal ->
                record.append(ActionOutcome.NOT_SENT, refusal.name)
                return@withContext WriteResult.NotSent(refusal.reason())
            }
            if (!session.isLive()) {
                record.append(ActionOutcome.NOT_SENT, SESSION_CLOSED)
                return@withContext WriteResult.NotSent(NotSentReason.SESSION)
            }
            // No row before the call, no call: a write must never go out without a trace.
            if (!record.append(ActionOutcome.STARTED, null)) return@withContext WriteResult.NotSent(NotSentReason.LOG_UNAVAILABLE)
            val result = withTimeoutOrNull(SEND_BOUND) { sendWhileOpen(session, ticket) } ?: WriteResult.Unknown(TIMEOUT)
            record.append(result)
            result
        }
    }

    /**
     * The send, or [WriteResult.Unknown] soon after the session closes: a closed session must not keep it waiting.
     *
     * A close does not overtake the sender's own answer at once: for up to [CLOSED_ANSWER_GRACE] after it, the sender
     * may still say what happened. A full lock while an attempt waits for its TLS handshake closes the session; talos-kmp
     * then ends the client's sockets at once, and a call that failed before its request was written is one that sent
     * nothing (the transport marks it, and the closed client tries no further endpoint), so the channel answers
     * [NotSentReason.SESSION] within moments (poctos A4, 10 December 2026). The library guarantees that answer, so it is
     * taken; a sender with no answer by then stays [WriteResult.Unknown] with [SESSION_CLOSED], as every answer the
     * library cannot vouch for already is. That includes a lock during a TCP connect that hangs: the library ends sockets
     * from the TLS layer on, so the connect runs to its own timeout, as long as the grace, and may answer too late.
     * The answer is taken as it is, never made better.
     *
     * Whatever the sender throws is an unknown outcome too, since the request may have left before it threw: the started
     * row then still gets its outcome, and nothing escapes to the screen. A cancellation from inside the sender counts
     * the same; only the cancellation of this send itself (its session closed first, or its bound ran out) ends it.
     */
    private suspend fun sendWhileOpen(session: ClusterSession, ticket: WriteTicket): WriteResult = coroutineScope {
        val closed = async {
            sessions.live.first { live -> live.none { it === session } }
            WriteResult.Unknown(SESSION_CLOSED)
        }
        val sent = async {
            try {
                session.writes.send(ticket)
            } catch (cancelled: CancellationException) {
                if (!isActive) throw cancelled
                WriteResult.Unknown(SENDER_CANCELLED)
            } catch (_: Throwable) {
                WriteResult.Unknown(EXCEPTION)
            }
        }
        val first = select<WriteResult?> {
            sent.onAwait { it }
            closed.onAwait { null }
        }
        (first ?: withTimeoutOrNull(CLOSED_ANSWER_GRACE) { sent.await() } ?: closed.await())
            .also { coroutineContext.cancelChildren() }
    }

    /** The target the plan made of what the node said, as [PlanMachineWrite] makes it: the same name, the same type. */
    private fun WriteTarget.isWhat(identity: NodeIdentity): Boolean =
        hostname.isNotBlank() && identity.hostname == hostname && (identity.machineType != MachineType.WORKER) == controlPlane

    private fun ClusterSession.isLive(): Boolean = sessions.live.value.any { it === this }

    private fun TicketRefusal.reason(): NotSentReason = when (this) {
        TicketRefusal.LOCKED -> NotSentReason.LOCKED
        TicketRefusal.WINDOW_CLOSED -> NotSentReason.WINDOW_CLOSED
        TicketRefusal.EXPIRED -> NotSentReason.LAPSED
        TicketRefusal.USED -> NotSentReason.TICKET_REFUSED
    }

    /** One write on its way to the log: the rows of one attempt differ only in time, outcome and detail. */
    private inner class Record(
        private val cluster: TalosCluster,
        private val target: WriteTarget,
        private val action: MachineAction,
        private val attempt: String,
    ) {
        /** False when the log did not take the row in time. A log that hangs must not hold the write up for good. */
        suspend fun append(outcome: ActionOutcome, detail: String?): Boolean = try {
            withTimeoutOrNull(LOG_TIMEOUT) {
                log.append(
                    ActionLogEntry(
                        at = clock.now(),
                        attempt = attempt,
                        cluster = cluster.id,
                        clusterName = cluster.name,
                        roles = cluster.identity.roles.names,
                        node = target.node,
                        hostname = target.hostname,
                        action = action.kind,
                        outcome = outcome,
                        detail = detail,
                    ),
                )
            } != null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }

        suspend fun append(result: WriteResult) {
            when (result) {
                is WriteResult.Accepted -> append(ActionOutcome.ACCEPTED, result.actorId.take(DETAIL_MAX))
                is WriteResult.Refused -> append(ActionOutcome.REFUSED, result.detail?.take(DETAIL_MAX) ?: detailOf(result.failure))
                is WriteResult.Unknown -> append(ActionOutcome.UNKNOWN, result.reason.take(DETAIL_MAX))
                is WriteResult.NotSent -> append(ActionOutcome.NOT_SENT, result.reason.name)
            }
        }
    }

    companion object {
        /**
         * A copy of this use case for `domain-testing`'s `TestWriteAuthority` only. The constructor is private as defence
         * in depth; a copy on another repository would still get nothing the window's own repository does not allow.
         */
        @SecondWriteAuthority
        fun forTests(
            clusters: ClusterRepository,
            sessions: ClusterSessions,
            window: WriteWindow,
            log: ActionLog,
            seen: SeenLeaving,
            clock: Clock,
            ids: IdGenerator,
        ): SendMachineWrite = SendMachineWrite(clusters, sessions, window, log, seen, clock, ids)

        /** A reboot's or a shutdown's call ends in the library after its call timeout (10 s) per endpoint. */
        val SEND_BOUND: Duration = 1.minutes

        /** How long a send whose session closed may still give its own answer: see [sendWhileOpen]. */
        val CLOSED_ANSWER_GRACE: Duration = 5.seconds

        val LOG_TIMEOUT: Duration = 10.seconds

        const val TIMEOUT: String = "TIMEOUT"
        const val SESSION_CLOSED: String = "SESSION_CLOSED"

        /** The sender threw: the request may have left. */
        const val EXCEPTION: String = "EXCEPTION"

        /** The sender was cancelled from inside, not by this send: the request may have left. */
        const val SENDER_CANCELLED: String = "SENDER_CANCELLED"
        private const val DETAIL_MAX = 64

        /** A fixed word per failure; a server's message stays out of the log. */
        fun detailOf(failure: TalosFailure): String = when (failure) {
            is TalosFailure.Server -> "SERVER_${failure.status.take(DETAIL_MAX)}"
            is TalosFailure.TlsVersionUnsupported -> "TLS_VERSION"
            // Not SERVER_NAME_MISMATCH, which would read as a server's status NAME_MISMATCH.
            is TalosFailure.ServerNameMismatch -> "NAME_MISMATCH"
            else -> failure::class.simpleName?.let(::screaming) ?: "FAILED"
        }

        /** `PermissionDenied` gives `PERMISSION_DENIED`. */
        private fun screaming(name: String): String = name.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), "_").uppercase()
    }
}
