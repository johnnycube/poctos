package io.github.johnnycube.poctos.data.talos.writes

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.NodeName
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.poctos.domain.write.WriteWindow
import io.github.johnnycube.taloskmp.client.TalosClient
import io.github.johnnycube.taloskmp.client.TalosException
import io.github.johnnycube.taloskmp.client.TalosFenceRefusedException
import io.github.johnnycube.taloskmp.client.writer
import io.github.johnnycube.taloskmp.writes.TalosWriter
import kotlin.coroutines.cancellation.CancellationException

/**
 * The only code in poctos that calls talos-kmp's writes: the module is the only one that declares the writes artifact
 * (`checkCompileClasspaths`), and in it only [writerFor] builds a writer, always with a [TicketCheck] (`WriterBytecodeTest`).
 *
 * Before anything else it refuses a ticket the window the app's graph gave it did not issue, then takes the write once
 * and refuses one for another cluster, and one for a node the library cannot name ([NodeName]), which nothing could ask
 * who it is either ([NotSentReason.UNVERIFIED]). It asks the ticket once more right before it builds the writer. The library then
 * asks the [TicketCheck] right before every endpoint attempt: an endpoint the user did not confirm sends nothing and
 * says so ([NotSentReason.SERVER_CHANGED]); a write other than the confirmed one sends nothing either
 * ([NotSentReason.TICKET_REFUSED]), nor does a ticket that lapsed after the take ([NotSentReason.LAPSED]: a lock, the
 * window, its time). It sends exactly the write the ticket holds, once, with the
 * library's defaults: no force and no power cycle; the library has no upgrade, and the check
 * refuses every action but the confirmed one. Nothing is repeated here or in the library.
 *
 * What the call ends with, in this order, as in pock8s: the check's refusal, certain and never retried; a cancellation,
 * rethrown as it is, never taken for "nothing was sent" (the domain's send tells its own from one that came out of the
 * call, `SENDER_CANCELLED`); the library's unknown outcome, `SESSION_CLOSED` when the session closed under it; its
 * other failures, through the gateway's mapping, but `Unavailable` from a closed session is "not sent"
 * ([NotSentReason.SESSION]): talos-kmp gives it for a client closed before an attempt, with nothing sent; and
 * `TalosFenceRefusedException`, its path guard refusing the request, a fault of the library with nothing sent
 * ([LIBRARY_REFUSED_DETAIL] in the action log), never retried. On the JVM a cancellation is an `IllegalStateException`,
 * as that exception is, so its catch comes first.
 */
internal class TalosMachineWrites(
    private val clusterId: ClusterId,
    private val connection: WriteConnection,
    /** The app's one write authority, from its graph: a ticket another window issued sends nothing here. */
    private val window: WriteWindow,
) : MachineWrites {
    override suspend fun send(ticket: WriteTicket): WriteResult {
        if (!ticket.issuedBy(window)) return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        // Taken first: a ticket for another cluster is spent too, so it cannot be tried on the right one afterwards.
        val write = ticket.takeSend() ?: return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        if (ticket.cluster != clusterId) return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        if (!NodeName.isAskable(write.node)) return WriteResult.NotSent(NotSentReason.UNVERIFIED, TalosFailure.UnaskableNode)
        val client = connection.client
        // Asked here too, without taking the ticket again; talos-kmp asks it once more right before each attempt leaves.
        if (!ticket.stillAllowed()) return WriteResult.NotSent(NotSentReason.LAPSED)
        val armed = client.writerFor(ticket, write)
        return try {
            // talos-kmp runs the call on the transport's streams, which queue no write behind other calls, and asks the
            // check right before each endpoint attempt leaves.
            val accepted = when (write.action) {
                MachineAction.Reboot -> armed.writer.reboot(write.node)
                MachineAction.Shutdown -> armed.writer.shutdown(write.node)
            }
            WriteResult.Accepted(accepted.actorId)
        } catch (@Suppress("SwallowedException") e: TalosException.NotSent) {
            // Certainly nothing was sent, and nothing is tried again. detekt: the check says why, the exception no more.
            val reason = when (armed.check.refusal) {
                TicketCheck.Refusal.SERVER -> NotSentReason.SERVER_CHANGED
                TicketCheck.Refusal.LAPSED -> NotSentReason.LAPSED
                // A refusal the check did not note is the library's own: not the user's lock, so not a lapse.
                TicketCheck.Refusal.MISMATCH, null -> NotSentReason.TICKET_REFUSED
            }
            WriteResult.NotSent(reason)
        } catch (e: CancellationException) {
            // The request may have left: never "nothing was sent". Before the fence refusal below: both are IllegalStateExceptions.
            throw e
        } catch (e: TalosException.UnknownOutcome) {
            WriteResult.Unknown(if (connection.closed.value) SendMachineWrite.SESSION_CLOSED else e.status ?: NO_ANSWER)
        } catch (e: TalosException) {
            // A client closed before an attempt is Unavailable, with nothing sent.
            if (e is TalosException.Unavailable && connection.closed.value) {
                WriteResult.NotSent(NotSentReason.SESSION)
            } else {
                WriteResult.Refused(connection.failure(e))
            }
        } catch (@Suppress("SwallowedException") e: TalosFenceRefusedException) {
            // talos-kmp's path guard refused the request: a fault of the library, nothing sent, not tried again. detekt: its text is
            // for the library's developers, and LIBRARY_REFUSED_DETAIL says what the user needs.
            WriteResult.Refused(LIBRARY_REFUSED, LIBRARY_REFUSED_DETAIL)
        }
    }

    /** A writer of the session's client and the check it asks, for the mapping of a refusal. */
    private class Armed(val writer: TalosWriter, val check: TicketCheck)

    /**
     * The one place that builds a writer: of the session's client, with a [TicketCheck] of [ticket] and the [write] it
     * handed out, built right here. talos-kmp has no writer without a check; never another check (`WriterBytecodeTest`).
     * Private here, since one adapter sends; pock8s has it internal at the top level of its `TicketCheck.kt`, for its
     * three.
     */
    private fun TalosClient.writerFor(ticket: WriteTicket, write: MachineWrite): Armed {
        val check = TicketCheck(ticket, write)
        return Armed(writer(check), check)
    }

    private companion object {
        /** The library could not tell: a timeout, a call that broke after its request left, or an answer not to trust. */
        const val NO_ANSWER = "NO_ANSWER"
    }
}
