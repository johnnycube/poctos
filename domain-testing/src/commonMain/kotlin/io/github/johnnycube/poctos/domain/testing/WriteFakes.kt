package io.github.johnnycube.poctos.domain.testing

import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SameMachine
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.port.ActionLog
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.write.ReauthPrompt
import io.github.johnnycube.poctos.domain.write.ReauthProof
import io.github.johnnycube.poctos.domain.write.ReauthProofVerifier
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.WriteTicket
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlin.time.Instant

/**
 * The writes of a [FakeClusterSession], as the gateway's adapter behaves: it claims the ticket first and refuses one
 * that was used, ran out, lost its window or names another cluster. [answer] says what the node answers (accepted by
 * default); [hold] keeps the call open until [release], as a node that has not answered. Every write sent is in [sent].
 */
class FakeMachineWrites(private val clusterId: ClusterId) : MachineWrites {
    val sent: MutableList<MachineWrite> = mutableListOf()
    var refusedTickets: Int = 0
        private set
    var answer: (MachineWrite) -> WriteResult = { WriteResult.Accepted("actor-${sent.size}") }

    /** Calls wait for [release] while set. A cancelled call ends; nothing about it is known then. */
    var hold: CompletableDeferred<Unit>? = null

    /** Called with each write the node accepted, for the demo's progress. */
    var onAccepted: (MachineWrite) -> Unit = {}

    /**
     * While set, a ticket is put in [kept] unclaimed and nothing is sent, as if the call never left: a gateway test hands
     * it to the real adapter afterwards.
     */
    var keepTickets: Boolean = false
    val kept: MutableList<WriteTicket> = mutableListOf()

    fun release() {
        hold?.complete(Unit)
        hold = null
    }

    override suspend fun send(ticket: WriteTicket): WriteResult {
        if (keepTickets) {
            kept += ticket
            return WriteResult.Unknown("KEPT")
        }
        val write = ticket.claimForTests()
        if (write == null || ticket.cluster != clusterId) {
            refusedTickets++
            return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        }
        sent += write
        hold?.await()
        return answer(write).also { if (it is WriteResult.Accepted) onAccepted(write) }
    }
}

/** The action log in memory. [failing] makes every append throw, as a database that cannot write. */
class FakeActionLog : ActionLog {
    private val rows = MutableStateFlow<List<ActionLogEntry>>(emptyList())
    var failing: Boolean = false

    /** Makes every read throw, as a database that cannot be read. */
    var unreadable: Boolean = false

    /** Runs before each [sentSince]: for what another send does while this one reads. */
    var onRead: suspend () -> Unit = {}

    /** Runs before each row is taken: for a lock that lands while a row is written. */
    var onAppend: suspend (ActionLogEntry) -> Unit = {}

    val all: List<ActionLogEntry> get() = rows.value

    override suspend fun append(entry: ActionLogEntry) {
        onAppend(entry)
        check(!failing) { "the log cannot write" }
        rows.value = rows.value + entry
    }

    override fun observeSent(machine: SameMachine): Flow<List<ActionLogEntry>> = rows.map { all ->
        check(!unreadable) { "the log cannot be read" }
        val attempts = all.filter { it.outcome == ActionOutcome.STARTED && machine.isIn(it) }.map { it.attempt }.toSet()
        all.filter { it.attempt in attempts }
    }

    override suspend fun sentSince(machine: SameMachine, since: Instant): List<ActionLogEntry> {
        onRead()
        check(!unreadable) { "the log cannot be read" }
        val recent = rows.value.filter { it.outcome != ActionOutcome.NOT_SENT && it.at > since && machine.isIn(it) }
        val attempts = recent.map { it.attempt }.toSet()
        return rows.value.filter { it.attempt in attempts }
    }
}

/**
 * The prompt and its verifier in one, as the platform adapter is: [authenticate] issues a proof when [answer] is a
 * success, and [redeem] takes each issued proof once, for its purpose. [revokeAll] drops them, as the lock does.
 */
class FakeReauth : ReauthPrompt, ReauthProofVerifier {
    private class Issued(override val purpose: ReauthPurpose) : ReauthProof

    private val outstanding = mutableListOf<Issued>()
    val prompts: MutableList<ReauthPurpose> = mutableListOf()

    /** Null: the prompt succeeds. A failure: the prompt ends with it, `AuthenticationCancelled` for a dismissed one. */
    var failure: TalosFailure? = null

    /** Runs while the prompt is up, after the user's answer: for a lock that lands then. */
    var duringPrompt: suspend () -> Unit = {}

    override suspend fun authenticate(purpose: ReauthPurpose): Outcome<ReauthProof> {
        prompts += purpose
        duringPrompt()
        failure?.let { return Outcome.Failure(it) }
        return Outcome.Success(Issued(purpose).also { outstanding += it })
    }

    override suspend fun redeem(proof: ReauthProof, purpose: ReauthPurpose): Boolean {
        val issued = outstanding.firstOrNull { it === proof } ?: return false
        outstanding.remove(issued)
        return issued.purpose == purpose
    }

    fun revokeAll() {
        outstanding.clear()
    }
}
