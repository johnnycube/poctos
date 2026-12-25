package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.SameMachine
import io.github.johnnycube.poctos.domain.port.ActionLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlin.time.Instant

/**
 * The action log of the app: the rows of the demo cluster stay in memory and go with the process, as its machines do, and all
 * others go to [real], the database, which keeps its newest rows whatever happens and would keep the demo's among them.
 *
 * A row goes by the id of its cluster. A question goes to memory alone only when it is about the demo and nothing else, by its CA
 * and its registrations; any other question asks the database, joined with memory where the demo is among the registrations. When
 * in doubt it is the database.
 */
class DemoActionLog(private val real: ActionLog) : ActionLog {
    private val rows = MutableStateFlow<List<ActionLogEntry>>(emptyList())

    override suspend fun append(entry: ActionLogEntry) {
        if (entry.cluster.isDemo) rows.update { (it + entry).takeLast(KEPT) } else real.append(entry)
    }

    override fun observeSent(machine: SameMachine): Flow<List<ActionLogEntry>> {
        val made = rows.map { it.sent(machine) }.distinctUntilChanged()
        return when {
            machine.isOfTheDemoAlone -> made
            machine.mayBeOfTheDemo -> combine(real.observeSent(machine), made, ::joined)
            else -> real.observeSent(machine)
        }
    }

    override suspend fun sentSince(machine: SameMachine, since: Instant): List<ActionLogEntry> = when {
        machine.isOfTheDemoAlone -> rows.value.sentSince(machine, since)
        machine.mayBeOfTheDemo -> joined(real.sentSince(machine, since), rows.value.sentSince(machine, since))
        else -> real.sentSince(machine, since)
    }

    private val SameMachine.isOfTheDemoAlone: Boolean
        get() = cluster.ca == DemoClusterRow.CA_FINGERPRINT && cluster.registrations == setOf(ClusterId.DEMO)

    private val SameMachine.mayBeOfTheDemo: Boolean get() = ClusterId.DEMO in cluster.registrations

    private fun joined(stored: List<ActionLogEntry>, made: List<ActionLogEntry>): List<ActionLogEntry> =
        (stored + made).sortedBy { it.at }

    /** As the database's `selectSent`: every row of the attempts on [machine] that have a started row. */
    private fun List<ActionLogEntry>.sent(machine: SameMachine): List<ActionLogEntry> =
        ofAttemptsWith { it.outcome == ActionOutcome.STARTED && machine.isIn(it) }

    /** As the database's `selectSentSince`: every row of the attempts on [machine] sent or answered later than [since]. */
    private fun List<ActionLogEntry>.sentSince(machine: SameMachine, since: Instant): List<ActionLogEntry> =
        ofAttemptsWith { it.outcome != ActionOutcome.NOT_SENT && it.at > since && machine.isIn(it) }

    private fun List<ActionLogEntry>.ofAttemptsWith(row: (ActionLogEntry) -> Boolean): List<ActionLogEntry> {
        val attempts = filter(row).map { it.attempt }.toSet()
        return filter { it.attempt in attempts }
    }

    private companion object {
        /** Far more than anyone confirms by hand while the app runs, and a bound on the memory. */
        const val KEPT = 500
    }
}
