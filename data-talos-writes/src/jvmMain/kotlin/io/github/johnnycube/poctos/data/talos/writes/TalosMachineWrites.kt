package io.github.johnnycube.poctos.data.talos.writes

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.poctos.domain.write.WriteWindow
import io.github.johnnycube.taloskmp.client.TalosException
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * The only code in poctos that calls talos-kmp's writes (`WritesArchitectureTest`). Before anything else it refuses a
 * ticket the window the app's graph gave it did not issue, then takes the write once and refuses one for another
 * cluster; right before the call it refuses a client the gateway reports for another cluster than the confirmed one
 * ([NotSentReason.SERVER_CHANGED]) and asks the ticket again. It sends exactly the write the ticket holds, once, with the
 * library's defaults: no force and no power cycle (Q68, spec "Writes"). The library's upgrade is never called (Q66):
 * `WritesArchitectureTest` holds every source, this one included, to that. Nothing is repeated here or in the library.
 */
internal class TalosMachineWrites(
    private val clusterId: ClusterId,
    private val connection: WriteConnection,
    private val ioContext: CoroutineContext,
    /** The app's one write authority, from its graph: a ticket another window issued sends nothing here. */
    private val window: WriteWindow,
) : MachineWrites {
    override suspend fun send(ticket: WriteTicket): WriteResult {
        if (!ticket.issuedBy(window)) return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        // Taken first: a ticket for another cluster is spent too, so it cannot be tried on the right one afterwards.
        val write = ticket.takeSend() ?: return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        if (ticket.cluster != clusterId) return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        val connected = connection.client
        // The gateway's report for the session's client must be the cluster the user confirmed (Q13), whatever cluster id
        // it was wired to; a mismatch is its own outcome, so the log and the screen say what happened (A2 review L6).
        if (!ticket.server.admits(connected.endpoints, connected.caFingerprint)) return WriteResult.NotSent(NotSentReason.SERVER_CHANGED)
        val client = connected.client
        return try {
            val accepted = withContext(ioContext) {
                // Asked again on the thread that calls, right before the call: switching to it may wait.
                if (!ticket.stillAllowed()) return@withContext null
                when (write.action) {
                    MachineAction.Reboot -> client.reboot(write.node)
                    MachineAction.Shutdown -> client.shutdown(write.node)
                }
            } ?: return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
            WriteResult.Accepted(accepted.actorId, accepted.ack)
        } catch (e: TalosException.UnknownOutcome) {
            WriteResult.Unknown(e.status ?: NO_ANSWER)
        } catch (e: TalosException) {
            WriteResult.Refused(connection.failure(e))
        } catch (e: IllegalArgumentException) {
            // The library refuses a node it cannot name before any call: nothing left.
            WriteResult.Refused(TalosFailure.Unexpected(e.message.orEmpty().take(MAX_MESSAGE)))
        }
    }

    private companion object {
        /** The library could not tell: a timeout, a call that broke after its request left, or an answer not to trust. */
        const val NO_ANSWER = "NO_ANSWER"
        const val MAX_MESSAGE = 300
    }
}
