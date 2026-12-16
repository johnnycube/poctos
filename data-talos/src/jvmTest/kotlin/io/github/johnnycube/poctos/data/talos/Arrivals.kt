package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.taloskmp.client.LogLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * The writes that arrive at the two throwaway machines, by the log of the control plane node's apid: every call from outside
 * goes through that apid, which no test here reboots. A log that is not open, ended or lost lines fails the test; it never
 * reads as "nothing arrived".
 */
internal class Arrivals private constructor(private val call: suspend () -> Unit, private val end: () -> Unit) : AutoCloseable {
    private val arrived = CopyOnWriteArrayList<Pair<MachineActionKind, String>>()

    /** The calls of this class's own kind seen in the log, whoever made them. */
    private val calls = AtomicInteger()

    /** Why the log cannot be trusted any more; null while it can. */
    @Volatile
    private var broken: String? = null

    private suspend fun read(log: Flow<LogLine>) {
        val failure = runCatching {
            log.collect { line ->
                if (line.skippedBefore > 0) broken = "lost ${line.skippedBefore} lines"
                if ("[$SERVICE/Version]" in line.text) calls.incrementAndGet()
                val kind = METHODS.entries.firstOrNull { "[$SERVICE/${it.value}]" in line.text }?.key ?: return@collect
                arrived += kind to Regex("""[;(]node=([^;)]*)""").find(line.text)?.groupValues?.get(1).orEmpty()
            }
        }.exceptionOrNull()
        broken = broken ?: "ended: $failure"
    }

    /** Waits until the log has caught up with calls made now, so that what is not in it did not arrive. */
    suspend fun all(): List<Pair<MachineActionKind, String>> {
        val caughtUp = withTimeoutOrNull(PATIENCE) {
            repeat(2) {
                val before = calls.get()
                while (calls.get() == before && broken == null) {
                    call()
                    delay(500.milliseconds)
                }
            }
        }
        check(caughtUp != null) { "apid's log shows no call within $PATIENCE" }
        check(broken == null) { "apid's log $broken" }
        return arrived.toList()
    }

    override fun close() = end()

    companion object {
        private const val SERVICE = "/machine.MachineService"
        private val METHODS = mapOf(MachineActionKind.REBOOT to "Reboot", MachineActionKind.SHUTDOWN to "Shutdown")
        private val PATIENCE: Duration = 20.seconds

        /**
         * Follows [log] in [scope] and returns once it shows a [call] (`Version`) made after that: whoever has an [Arrivals] may
         * send, and misses nothing. [end] runs at its close, and when the log does not open.
         */
        suspend fun open(log: Flow<LogLine>, scope: CoroutineScope, call: suspend () -> Unit, end: () -> Unit): Arrivals {
            val arrivals = Arrivals(call, end)
            scope.launch { arrivals.read(log) }
            try {
                arrivals.all()
            } catch (e: Exception) {
                end()
                throw e
            }
            return arrivals
        }
    }
}
