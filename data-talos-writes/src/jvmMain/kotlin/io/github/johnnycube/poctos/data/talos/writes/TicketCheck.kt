package io.github.johnnycube.poctos.data.talos.writes

import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.taloskmp.writes.ConnectionTrust
import io.github.johnnycube.taloskmp.writes.OutgoingWrite
import io.github.johnnycube.taloskmp.writes.RebootMode
import io.github.johnnycube.taloskmp.writes.SendCheck
import io.github.johnnycube.taloskmp.writes.TrustKind
import io.github.johnnycube.taloskmp.writes.WriteAction
import kotlinx.coroutines.flow.MutableStateFlow
import java.security.MessageDigest
import kotlin.io.encoding.Base64

/**
 * The channel's last word on a write (M4-5 step A3): talos-kmp asks it right before every endpoint attempt of the write
 * leaves, with exactly what that attempt sends ([OutgoingWrite]). It says yes only when all of these hold at that moment:
 *
 * - the attempt goes to one of the endpoints the user confirmed ([WriteTicket.server], read by the window from its own
 *   repository), whatever cluster the gateway wired the client to (Q13), and over a connection that trusts exactly the
 *   confirmed cluster's CA: `OutgoingWrite.trust`, which talos-kmp fills in from the client's own TLS setup, must be
 *   [TrustKind.CUSTOM_CA] with the SHA-256 of every certificate of the stored CA PEM, in order ([trustOf]). Another CA,
 *   one more or one fewer certificate, another order, or a trust the library cannot name ([TrustKind.UNKNOWN]) is
 *   another server;
 * - the attempt is exactly the [expected] write the ticket handed out: the same action, reboot or shutdown, the same node,
 *   the default reboot mode, no force (Q68). Any other action is refused, one that a later talos-kmp adds too: the library
 *   has no upgrade in 1.0, and this is what refuses it when it comes back (Q66);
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
        /**
         * The attempt's endpoint is not one the user confirmed, or its connection trusts another CA: the client is of
         * another cluster.
         */
        SERVER,

        /** The attempt is not the write the ticket handed out. */
        MISMATCH,

        /** The ticket no longer holds: expired, the app locked or went to the background, or the window closed. */
        LAPSED,
    }

    /** The trust every attempt must have, from the confirmed CA; null, when it has no certificate, admits none. */
    private val confirmedTrust: ConnectionTrust? = ticket.server.caPem?.let(::trustOf)

    private val noted = MutableStateFlow<Refusal?>(null)

    /** Why this check first refused an attempt, or null when it never did. */
    val refusal: Refusal? get() = noted.value

    override fun allows(write: OutgoingWrite): Boolean {
        val refused = verdict(write) ?: return true
        noted.compareAndSet(null, refused)
        return false
    }

    private fun verdict(write: OutgoingWrite): Refusal? = when {
        !ticket.server.admits(write.endpoint) || confirmedTrust == null || write.trust != confirmedTrust -> Refusal.SERVER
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
        return write.action == action && write.node == expected.node && write.rebootMode == mode && !write.force
    }
}

/**
 * The trust a client of [caPem] reports, as talos-kmp describes it ([ConnectionTrust]): [TrustKind.CUSTOM_CA] with the
 * SHA-256 of the DER of each `CERTIFICATE` block of the PEM, in the PEM's order, lowercase hex. Null when the PEM has no
 * certificate or one that does not decode, so that nothing is admitted. The gateway's tests hold it to the library's own
 * reading by a write that only goes out when the two agree (`TalosWritesTest`).
 */
internal fun trustOf(caPem: String): ConnectionTrust? {
    val blocks = PEM_CERTIFICATE.findAll(caPem).map { it.groupValues[1] }.toList()
    if (blocks.isEmpty()) return null
    val digests = blocks.map { body ->
        val der = try {
            Base64.Mime.decode(body)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (der.isEmpty()) return null
        MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
    return ConnectionTrust(TrustKind.CUSTOM_CA, digests)
}

/** A certificate block of a PEM, `-----BEGIN CERTIFICATE-----` (or `X509 CERTIFICATE`) to its end line, its body. */
private val PEM_CERTIFICATE = Regex("""-----BEGIN (?:X509 )?CERTIFICATE-----([A-Za-z0-9+/=\s]*)-----END (?:X509 )?CERTIFICATE-----""")
