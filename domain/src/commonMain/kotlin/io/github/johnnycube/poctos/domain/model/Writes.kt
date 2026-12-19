package io.github.johnnycube.poctos.domain.model

import kotlin.time.Instant

// The two writes of poctos (spec, "Writes"): reboot and shutdown of one machine. Nothing else changes a machine. The
// upgrade waits for after 1.0 (docs/ROADMAP.md), until there is more experience with writes. Force, the
// staged upgrade and the power-cycle mode are not offered either: the gateway sends the library's defaults.

/**
 * What a write does, and the Talos roles that may do it, as Talos 1.12 to 1.14 and v1.15.0-rc.0 check them
 * (`machined.go`).
 */
enum class MachineActionKind(val requiredRoles: Set<TalosRole>) {
    REBOOT(setOf(TalosRole.OPERATOR, TalosRole.ADMIN)),
    SHUTDOWN(setOf(TalosRole.OPERATOR, TalosRole.ADMIN)),
}

/**
 * Whether a certificate with these roles may make [kind]. `os:impersonator` does not count: Talos does not let it. Nor does
 * a role with blanks around its name ([TalosRoles.padded]), though Talos accepts it.
 */
fun TalosRoles.allows(kind: MachineActionKind): Boolean = known.any { it in kind.requiredRoles }

sealed interface MachineAction {
    val kind: MachineActionKind

    data object Reboot : MachineAction {
        override val kind: MachineActionKind = MachineActionKind.REBOOT
    }

    data object Shutdown : MachineAction {
        override val kind: MachineActionKind = MachineActionKind.SHUTDOWN
    }
}

/** The machine a write goes to, as the screen shows it: the node the call names, its hostname and its type. */
data class WriteTarget(val node: String, val hostname: String, val controlPlane: Boolean)

/** One write as the gateway sends it: one node, one action. Only a claimed ticket hands one out. */
data class MachineWrite(val node: String, val action: MachineAction)

/** How a write ended. Accepted is not done: Talos answers first and acts afterwards. */
sealed interface WriteResult {
    /** The node started the action. [actorId] is the id Talos gave it. */
    data class Accepted(val actorId: String) : WriteResult

    /**
     * The node refused, or no endpoint could be reached: nothing happened. [detail] is the action log's word when the
     * failure's own would not say it, as `LIBRARY_REFUSED` for a write talos-kmp refused to send (a fault of the library).
     */
    data class Refused(val failure: TalosFailure, val detail: String? = null) : WriteResult

    /**
     * The write may or may not have happened: [reason] is what made it so, a gRPC status name, `TIMEOUT`,
     * `SESSION_CLOSED` or `NO_ANSWER`. Never retried.
     */
    data class Unknown(val reason: String) : WriteResult

    /** poctos did not send it. [failure] is the session's, when the session could not be opened. */
    data class NotSent(val reason: NotSentReason, val failure: TalosFailure? = null) : WriteResult
}

enum class NotSentReason {
    /** The certificate's role does not allow the action. */
    NOT_ALLOWED,

    /** The confirmation does not answer the action's friction, or does not name a previous unknown outcome. */
    NOT_CONFIRMED,

    /** No write window was open when the write was confirmed. */
    NO_WINDOW,

    /** The window it was confirmed in closed, even if another one opened since. */
    WINDOW_CLOSED,

    /** The app locked or went to the background after the confirmation. */
    LOCKED,

    /**
     * The write channel refused the ticket: what was about to leave was not the confirmed write, or the ticket was used,
     * foreign, for another cluster, or had lapsed already when the channel took it (which `takeSend` does not tell apart).
     */
    TICKET_REFUSED,

    /**
     * The confirmation stopped holding after the write channel took the ticket and before the write left: the app locked
     * or went to the background, the write window closed, or the ticket ran out, for example while the client opened or
     * between two endpoints. Nothing was sent; confirming again sends it. Apart from [TICKET_REFUSED], which is a mismatch
     * or a fault, so the user can tell that their own lock or window stopped it.
     */
    LAPSED,

    /**
     * The write channel found the session's endpoints or CA other than the ones the user confirmed:
     * the cluster's registration changed since, or the session is wired to another cluster. Nothing was sent.
     */
    SERVER_CHANGED,

    /** The session could not be opened, or closed before the send. */
    SESSION,

    /** The action log could not take the row that must come before the call. */
    LOG_UNAVAILABLE,

    /** The screen went away before the send. */
    CANCELLED,

    /** Right before the send, the node said it is not the machine confirmed: another name, or another type. */
    OTHER_MACHINE,

    /** Right before the send, the node could not say what it is. */
    UNVERIFIED,

    /**
     * Right before the send, etcd's quorum or the only control plane node would not have survived the write, or poctos
     * could not tell.
     */
    ETCD_QUORUM,

    /**
     * An earlier write of this phone to the same machine has no end yet (`MachineHolds`): no answer, or accepted and the
     * machine not seen back or off. There is no way around it: it ends by itself, 10 minutes after that write at the latest.
     */
    EARLIER_WRITE,
}

/** One row of the action log. Rows are appended, never changed. */
enum class ActionOutcome {
    /** Written right before the call. Alone, after the process died, it reads as an unknown outcome. */
    STARTED,
    ACCEPTED,
    REFUSED,
    UNKNOWN,
    NOT_SENT,
}

/**
 * A row of the action log (spec, "The action log"). [attempt] ties the started row of a write to its outcome row.
 * [detail] is a short word: an actor id, a failure kind, a gRPC status or why it was not sent; never a server's
 * message, never a key.
 */
data class ActionLogEntry(
    val at: Instant,
    val attempt: String,
    val cluster: ClusterId,
    val clusterName: String,
    /** The roles of the client certificate that sent it, as Talos names them. */
    val roles: List<String>,
    val node: String,
    val hostname: String,
    val action: MachineActionKind,
    val outcome: ActionOutcome,
    val detail: String?,
    /**
     * The CA of the cluster it went to, which says that two registrations are one cluster, also once one was removed. Null
     * only in a row from before the log kept it.
     */
    val ca: CaFingerprint? = null,
)

/** The last write to one machine, as the action log tells it. */
data class LastWrite(
    val attempt: String,
    val at: Instant,
    val action: MachineActionKind,
    /** Never [ActionOutcome.STARTED]: a started row alone reads as [ActionOutcome.UNKNOWN]. */
    val outcome: ActionOutcome,
    val detail: String?,
) {
    val unknown: Boolean get() = outcome == ActionOutcome.UNKNOWN

    companion object {
        /** Detail of a started row whose outcome never came: the app stopped while the request was out. */
        const val NO_OUTCOME: String = "NO_OUTCOME"

        /**
         * What [sent], the rows of every write sent to a machine, oldest first, says of the last one: one whose outcome is
         * unknown and that nobody resolved before any other ([unresolved]), else the newest.
         */
        fun ofMachine(sent: List<ActionLogEntry>): LastWrite? = unresolved(sent) ?: of(attempts(sent).lastOrNull().orEmpty())

        /**
         * The newest write of [sent] whose outcome is unknown and that no later one resolved. What resolves it is a later
         * write sent to the same machine, at its address or under its hostname: that one was confirmed with the unknown
         * outcome named. A write in [sent] that shares neither with it went to another machine, whose address or name this
         * machine has now, and nobody was asked about the unknown one for it. An attempt that got its started row and was not
         * sent after all left the machine alone, so it resolves nothing.
         */
        fun unresolved(sent: List<ActionLogEntry>): LastWrite? {
            val attempts = attempts(sent)
            return attempts.withIndex().lastOrNull { (index, rows) ->
                of(rows)?.unknown == true && attempts.drop(index + 1).none { it.first().isToTheMachineOf(rows.first()) }
            }?.let { of(it.value) }
        }

        /** The rows of each attempt that left the app, or may have: one whose outcome is "not sent" did not, whatever row came first. */
        private fun attempts(rows: List<ActionLogEntry>): List<List<ActionLogEntry>> =
            rows.groupBy { it.attempt }.values.filter { of(it)?.outcome != ActionOutcome.NOT_SENT }

        private fun ActionLogEntry.isToTheMachineOf(other: ActionLogEntry): Boolean =
            node == other.node || (hostname.isNotEmpty() && hostname == other.hostname)

        /** The rows of one attempt, oldest first, folded: the outcome row if there is one. */
        fun of(rows: List<ActionLogEntry>): LastWrite? {
            val first = rows.firstOrNull() ?: return null
            val outcome = rows.lastOrNull { it.outcome != ActionOutcome.STARTED }
            return if (outcome == null) {
                LastWrite(first.attempt, first.at, first.action, ActionOutcome.UNKNOWN, NO_OUTCOME)
            } else {
                LastWrite(first.attempt, outcome.at, first.action, outcome.outcome, outcome.detail)
            }
        }
    }
}
