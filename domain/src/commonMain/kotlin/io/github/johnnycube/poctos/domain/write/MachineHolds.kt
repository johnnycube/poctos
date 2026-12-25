package io.github.johnnycube.poctos.domain.write

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.SameMachine
import io.github.johnnycube.poctos.domain.port.ActionLog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlin.time.Clock
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The machine a write was confirmed for: the address it went to and the name the node there gave itself. */
data class HeldMachine(val node: String, val hostname: String)

/**
 * An earlier write that still holds its machine. [accepted]: the node took it, and poctos has not seen the machine back;
 * without it the write has no answer yet. [since] is the answer, or the start while there is none. [sentAgo] and [left]
 * are whole minutes, for the screen: [left], rounded up, is how long it holds at most.
 */
data class WriteHold(
    val attempt: String,
    val action: MachineActionKind,
    /** Only this one ends the hold; [SameMachine] holds others that share its address or its name. */
    val machine: HeldMachine,
    val accepted: Boolean,
    val since: ComparableTimeMark,
    /** A poll after the write got a stage of leaving or booting from [machine]'s address; a failed poll is none. */
    val seenLeaving: Boolean,
    val sentAgo: Duration,
    val left: Duration,
)

/**
 * One write at a time for one machine, in the whole app (spec, "One write at a time"): the one owner of the rule. Nothing is
 * sent to a machine while an earlier write of this phone to it has no end: while it has no answer, or while the node
 * accepted it and poctos has not seen the machine back. Whatever happens, that ends [AT_MOST] after the answer. A
 * write that was refused, not sent or whose outcome is unknown holds nothing; an unknown one has to be named in the next
 * confirmation.
 *
 * `SendMachineWrite` asks and refuses; the screens only show it. [claim] checks and takes a machine in one step, so of two
 * sends at once exactly one goes out. The follower of a write ends its hold ([ended]).
 *
 * What this process sent is kept here, on the monotonic clock, for the life of the process: a wall clock that jumps frees
 * nothing. What an earlier run of the app sent comes from the action log, the first time its machine is asked about, with
 * the age the wall clock gives it then; from there it runs on the monotonic clock too. A row from the future, after a clock
 * that jumped back, counts as just written, so it holds for [AT_MOST] once and not until that time comes.
 *
 * One instance for the app ([SingleIn]): two would each allow a write. Any thread may call it.
 */
@SingleIn(AppScope::class)
@Inject
class MachineHolds(
    private val log: ActionLog,
    private val clock: Clock,
    private val timeSource: TimeSource.WithComparableMarks,
) {
    private enum class Phase { SENDING, ACCEPTED, ENDED }

    private data class Entry(
        val attempt: String,
        val action: MachineActionKind,
        val ca: CaFingerprint?,
        val registration: ClusterId,
        val node: String,
        val hostname: String,
        val phase: Phase,
        val since: ComparableTimeMark,
        val seenLeaving: Boolean = false,
    ) {
        val holds: Boolean get() = phase != Phase.ENDED && since.elapsedNow() < AT_MOST

        fun hold(): WriteHold {
            val ago = since.elapsedNow().coerceIn(Duration.ZERO, AT_MOST)
            val minutes = ago.inWholeMinutes.minutes
            return WriteHold(
                attempt,
                action,
                HeldMachine(node, hostname),
                phase == Phase.ACCEPTED,
                since,
                seenLeaving,
                minutes,
                AT_MOST - minutes,
            )
        }
    }

    /** Every write of this process and every one found in the log, by attempt. An ended one stays, so the log cannot bring it back. */
    private val entries = MutableStateFlow<Map<String, Entry>>(emptyMap())

    /** The write that holds [machine] now, or null. Of two, the one that holds longer. */
    suspend fun of(machine: SameMachine): WriteHold? {
        readLog(machine)
        return entries.value.holding(machine)
    }

    /** Whether what an earlier run sent comes from [log], by identity: for the app's graph test. */
    fun readsFrom(log: ActionLog): Boolean = this.log === log

    /** [of] as it changes: null once nothing holds [machine]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(machine: SameMachine): Flow<WriteHold?> = flow {
        readLog(machine)
        emitAll(
            entries.transformLatest { all ->
                while (true) {
                    val hold = all.holding(machine)
                    emit(hold)
                    if (hold == null) break
                    val elapsed = hold.since.elapsedNow()
                    // The minute turns, or the hold ends. Short steps, since a delay does not count the time the device slept.
                    delay((((elapsed.inWholeMinutes + 1).minutes) - elapsed).coerceIn(1.milliseconds, LONGEST_STEP))
                }
            },
        )
    }.distinctUntilChanged()

    /**
     * Takes [machine] for the write [started] describes, its started row, or returns the write that holds it. One step: the
     * check and the claim are one compare-and-set, so two claims of one machine never both succeed. From here the machine is
     * held until [accepted] and [ended], or [AT_MOST]. It reads no log: the caller asked [of] before, which took over an
     * earlier run's writes, and those never become more.
     */
    internal fun claim(machine: SameMachine, started: ActionLogEntry): WriteHold? {
        while (true) {
            val all = entries.value
            all.holding(machine)?.let { return it }
            if (entries.compareAndSet(all, all + (started.attempt to entry(started, Phase.SENDING, timeSource.markNow())))) return null
        }
    }

    /** The node took the write: it holds its machine from now on, until [ended] or for [AT_MOST]. */
    internal fun accepted(attempt: String) = change(attempt) { it.copy(phase = Phase.ACCEPTED, since = timeSource.markNow()) }

    /** The write holds its machine no longer: the machine is back, or nothing was accepted. */
    internal fun ended(attempt: String) = change(attempt) { it.copy(phase = Phase.ENDED) }

    /** A poll after the write got a stage of leaving or booting at the address it went to, for another follower that takes over. */
    internal fun sawLeaving(attempt: String) = change(attempt) { it.copy(seenLeaving = true) }

    /** The accepted write to [node] through [registration] that still holds it: the one a screen just sent. */
    internal fun acceptedOn(registration: ClusterId, node: String): WriteHold? = entries.value.values
        .filter { it.registration == registration && it.node == node && it.phase == Phase.ACCEPTED && it.holds }
        .maxByOrNull { it.since }?.hold()

    private val turns = MutableStateFlow<Map<CaFingerprint, Mutex>>(emptyMap())

    /** A turn to take in the cluster with this [ca], for one write to a control plane node ([EtcdTurn]). */
    internal fun etcdTurn(ca: CaFingerprint): EtcdTurn {
        turns.update { all -> if (ca in all) all else all + (ca to Mutex()) }
        return EtcdTurn(turns.value.getValue(ca))
    }

    private fun change(attempt: String, to: (Entry) -> Entry) =
        entries.update { all -> all[attempt]?.let { all + (attempt to to(it)) } ?: all }

    private fun Map<String, Entry>.holding(machine: SameMachine): WriteHold? =
        values.filter { it.holds && machine.isTarget(it.ca, it.registration, it.node, it.hostname) }.maxByOrNull { it.since }?.hold()

    /** Takes over what the log says of an earlier run's writes to [machine]. A started row alone is an unknown outcome, no hold. */
    private suspend fun readLog(machine: SameMachine) {
        val sent = log.sentSince(machine, clock.now() - AT_MOST)
        for (rows in sent.groupBy { it.attempt }.values) {
            val write = LastWrite.of(rows)?.takeIf { it.outcome == ActionOutcome.ACCEPTED } ?: continue
            val age = (clock.now() - write.at).coerceAtLeast(Duration.ZERO)
            if (age >= AT_MOST) continue
            val found = entry(rows.first(), Phase.ACCEPTED, timeSource.markNow() - age)
            entries.update { all -> if (write.attempt in all) all else all + (write.attempt to found) }
        }
    }

    private fun entry(row: ActionLogEntry, phase: Phase, since: ComparableTimeMark) =
        Entry(row.attempt, row.action, row.ca, row.cluster, row.node, row.hostname, phase, since)

    companion object {
        /** The end of every hold: a machine not seen back by then locks nobody out. */
        val AT_MOST: Duration = 10.minutes

        private val LONGEST_STEP: Duration = 5.seconds
    }
}

/**
 * One write to a control plane node at a time in a cluster, from the judgement of etcd to its started row: the judgement of
 * the next one reads that row and counts the node as away. Without it, two nodes judged at the same moment would each count
 * on the other. Not held while the node answers the write. [take] ends when it is cancelled, and [end] may be called twice.
 */
internal class EtcdTurn(private val mutex: Mutex) {
    suspend fun take() = mutex.lock(this)

    fun end() {
        if (mutex.holdsLock(this)) mutex.unlock(this)
    }
}
