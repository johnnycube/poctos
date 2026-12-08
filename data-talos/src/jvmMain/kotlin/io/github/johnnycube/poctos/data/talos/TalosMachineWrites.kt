package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.taloskmp.client.TalosClient
import io.github.johnnycube.taloskmp.client.TalosException
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * The only code in poctos that calls talos-kmp's writes (`WritesArchitectureTest`). It claims the ticket before
 * anything else, refuses one for another cluster, and sends exactly the write the ticket holds, once, with the
 * library's defaults: no force, no stage, no power cycle (spec, "Writes"). Nothing is repeated here or in the library.
 */
internal class TalosMachineWrites(
    private val clusterId: ClusterId,
    private val client: TalosClient,
    private val ioContext: CoroutineContext,
) : MachineWrites {
    override suspend fun send(ticket: WriteTicket): WriteResult {
        // Claimed first: a ticket for another cluster is spent too, so it cannot be tried on the right one afterwards.
        val write = ticket.claim() ?: return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        if (ticket.cluster != clusterId) return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        return try {
            val accepted = withContext(ioContext) {
                when (val action = write.action) {
                    MachineAction.Reboot -> client.reboot(write.node)
                    MachineAction.Shutdown -> client.shutdown(write.node)
                    is MachineAction.Upgrade -> client.upgrade(write.node, action.image, timeout = MachineWrites.UPGRADE_ANSWER_TIMEOUT)
                }
            }
            WriteResult.Accepted(accepted.actorId, accepted.ack)
        } catch (e: TalosException.UnknownOutcome) {
            WriteResult.Unknown(e.status ?: NO_ANSWER)
        } catch (e: TalosException) {
            WriteResult.Refused(TalosFailures.of(e))
        } catch (e: IllegalArgumentException) {
            // The library refuses a node or an image before any call: nothing left.
            WriteResult.Refused(TalosFailure.Unexpected(e.message.orEmpty().take(MAX_MESSAGE)))
        }
    }

    private companion object {
        /** The library could not tell: a timeout, a call that broke after its request left, or an answer not to trust. */
        const val NO_ANSWER = "NO_ANSWER"
        const val MAX_MESSAGE = 300
    }
}
