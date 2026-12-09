package io.github.johnnycube.poctos.data.talos.writes

import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.taloskmp.client.RebootMode
import io.github.johnnycube.taloskmp.writes.OutgoingWrite
import io.github.johnnycube.taloskmp.writes.SendCheck
import io.github.johnnycube.taloskmp.writes.WriteAction
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The channel's last word on a write (M4-5 step A3): talos-kmp asks it right before every endpoint attempt of the write
 * leaves, with exactly what that attempt sends ([OutgoingWrite]). It says yes only when all of these hold at that moment:
 *
 * - the attempt goes to one of the endpoints the user confirmed ([WriteTicket.server], read by the window from its own
 *   repository), whatever cluster the gateway wired the client to (Q13);
 * - the attempt is exactly the [expected] write the ticket handed out: the same action, reboot or shutdown and never an
 *   upgrade (Q66), the same node, the default reboot mode, no force, no image, no stage (Q68);
 * - the ticket is still good ([WriteTicket.stillAllowed]): not expired, the app not locked or in the background since the
 *   confirmation, the same window still open. So a lock or a closed window during the library's own waits (an endpoint
 *   that cannot be reached before the next is tried) stops the write.
 *
 * As talos-kmp requires of a check, it is idempotent, free of side effects and thread-safe: it never takes the ticket
 * ([WriteTicket.takeSend] happens before the writer is built, in [TalosMachineWrites]) and answers the same for the same
 * state, however often and from whichever thread it is asked. It notes why it first said no ([refusal]), for the outcome
 * the channel reports; the note never changes an answer.
 *
 * Built in one place only, the channel's `writerFor`, which the module's bytecode test holds to that.
 */
internal class TicketCheck(private val ticket: WriteTicket, private val expected: MachineWrite) : SendCheck {
    /** Why an attempt was refused. */
    enum class Refusal {
        /** The attempt's endpoint is not one the user confirmed: the client is of another cluster. */
        SERVER,

        /** The attempt is not the write the ticket handed out. */
        MISMATCH,

        /** The ticket no longer holds: expired, the app locked or went to the background, or the window closed. */
        LAPSED,
    }

    private val noted = MutableStateFlow<Refusal?>(null)

    /** Why this check first refused an attempt, or null when it never did. */
    val refusal: Refusal? get() = noted.value

    override fun allows(write: OutgoingWrite): Boolean {
        val refused = verdict(write) ?: return true
        noted.compareAndSet(null, refused)
        return false
    }

    private fun verdict(write: OutgoingWrite): Refusal? = when {
        !ticket.server.admits(write.endpoint) -> Refusal.SERVER
        !isExpected(write) -> Refusal.MISMATCH
        !ticket.stillAllowed() -> Refusal.LAPSED
        else -> null
    }

    private fun isExpected(write: OutgoingWrite): Boolean {
        val action = when (expected.action) {
            MachineAction.Reboot -> WriteAction.REBOOT
            MachineAction.Shutdown -> WriteAction.SHUTDOWN
        }
        val mode = if (action == WriteAction.REBOOT) RebootMode.DEFAULT else null
        return write.action == action && write.node == expected.node && write.rebootMode == mode && !write.force &&
            write.image == null && !write.stage
    }
}
