package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.NodeName
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/**
 * The end of a write in the demo: it changes [machines] in memory and has nothing else to send to. It takes a ticket as the real
 * write channel does (`TalosMachineWrites`), in the same order and with the same refusals: the ticket is the app's own window's,
 * is taken once, is for this cluster and a machine that can be named, and still holds right before the act. So a write in the demo
 * needs every step a real one needs, and nothing before this class knows that it is the demo.
 */
internal class DemoWrites(
    private val machines: DemoMachines,
    /** The app's one write authority, from its graph: a ticket another window issued does nothing here. */
    private val window: WriteWindow,
    private val closed: StateFlow<Boolean>,
) : MachineWrites {
    override suspend fun send(ticket: WriteTicket): WriteResult {
        if (!ticket.issuedBy(window)) return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        // Taken first, as there: a ticket for another cluster is spent too.
        val write = ticket.takeSend() ?: return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        if (!ticket.cluster.isDemo) return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        if (!NodeName.isAskable(write.node)) return WriteResult.NotSent(NotSentReason.UNVERIFIED, TalosFailure.UnaskableNode)
        delay(DemoSession.LATENCY)
        if (closed.value) return WriteResult.NotSent(NotSentReason.SESSION)
        if (!ticket.stillAllowed()) return WriteResult.NotSent(NotSentReason.LAPSED)
        val machine = machines.asked(write.node)
            ?: return WriteResult.Refused(TalosFailure.NotFound("demo: there is no machine ${write.node}"))
        return if (machines.act(machine, write.action.kind)) {
            WriteResult.Accepted(ACTOR)
        } else {
            WriteResult.Refused(TalosFailure.Unreachable(DemoSession.AWAY))
        }
    }

    private companion object {
        /** Where Talos names the id of what it started. */
        const val ACTOR = "demo"
    }
}
