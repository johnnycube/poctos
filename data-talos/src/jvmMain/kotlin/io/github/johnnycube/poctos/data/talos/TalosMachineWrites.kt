package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.poctos.domain.write.WriteWindow
import io.github.johnnycube.taloskmp.client.TalosClient
import io.github.johnnycube.taloskmp.client.TalosException
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * The only code in poctos that calls talos-kmp's writes (`WritesArchitectureTest`). It claims the ticket before
 * anything else, with the window the app's graph gave it, so it refuses a ticket of any other window; it refuses one for
 * another cluster, and sends exactly the write the ticket holds, once, with the
 * library's defaults: no force and no power cycle (Q68, spec "Writes"). The library's upgrade is never called (Q66):
 * `WritesArchitectureTest` holds every source, this one included, to that. Nothing is repeated here or in the library.
 */
internal class TalosMachineWrites(
    private val clusterId: ClusterId,
    private val client: TalosClient,
    private val ioContext: CoroutineContext,
    /** The app's one write authority, from its graph: a ticket another window minted sends nothing here. */
    private val authority: WriteWindow,
) : MachineWrites {
    override suspend fun send(ticket: WriteTicket): WriteResult {
        // Claimed first: a ticket for another cluster is spent too, so it cannot be tried on the right one afterwards.
        val write = ticket.claim(authority) ?: return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        if (ticket.cluster != clusterId) return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        return try {
            val accepted = withContext(ioContext) {
                when (write.action) {
                    MachineAction.Reboot -> client.reboot(write.node)
                    MachineAction.Shutdown -> client.shutdown(write.node)
                }
            }
            WriteResult.Accepted(accepted.actorId, accepted.ack)
        } catch (e: TalosException.UnknownOutcome) {
            WriteResult.Unknown(e.status ?: NO_ANSWER)
        } catch (e: TalosException) {
            WriteResult.Refused(TalosFailures.of(e))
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
