package io.github.johnnycube.poctos.domain.usecase.logs

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogFollow
import io.github.johnnycube.poctos.domain.model.LogLimits
import io.github.johnnycube.poctos.domain.model.LogMarker
import io.github.johnnycube.poctos.domain.model.LogPhase
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Follows one log of one machine into a bounded buffer (backlog P2-2) and hands out snapshots of it, at most one per
 * [batch]: a node sends what it keeps of a log within a fraction of a second, and a screen that drew every line on
 * its own would fall behind and lose lines in the gateway.
 *
 * [resume] continues an earlier follow of the same log: its lines stay, a [LogMarker.FollowedAgain] marks the gap, and
 * the stream asks for new lines only, so nothing is shown twice. Talos has no "since", so what the node wrote in
 * between is missing, and the marker says so. A follow that had no line yet starts afresh with the tail.
 *
 * The flow ends when the stream ends or fails, with that phase in its last snapshot; failures never throw. Run it as
 * work of the unlocked app (`WhileUnlocked`): a lock cancels it, which ends the call in the gateway before the session
 * closes, and the snapshot before the lock is what a resume continues.
 */
@Inject
class FollowLog(private val sessions: ClusterSessions) {
    operator fun invoke(
        cluster: ClusterId,
        node: String,
        source: LogSource,
        resume: LogFollow? = null,
        limits: LogLimits = LogLimits(),
        batch: Duration = BATCH,
    ): Flow<LogFollow> = channelFlow {
        val buffer = LogBuffer(limits, resume)
        val again = buffer.hasLines
        if (again) buffer.marker(LogMarker.FollowedAgain)
        var phase: LogPhase = LogPhase.Waiting
        send(buffer.snapshot(phase))
        val session = when (val opened = sessions.open(cluster)) {
            is Outcome.Failure -> {
                send(buffer.snapshot(LogPhase.Failed(opened.failure)))
                return@channelFlow
            }
            is Outcome.Success -> opened.value
        }
        // Bounded: when the screen's side is slower, the gateway holds the lines and says what it had to drop.
        val events = Channel<LogEvent>(EVENT_CAPACITY)
        launch {
            session.log(node, source, tailLines = if (again) 0 else limits.tailLines).collect { events.send(it) }
            events.close()
        }
        while (!phase.stopped) {
            var event = events.receiveCatching().getOrNull() ?: LogEvent.Ended
            while (true) {
                phase = when (event) {
                    is LogEvent.Line -> {
                        buffer.line(event.line)
                        LogPhase.Following
                    }
                    LogEvent.Ended -> LogPhase.Ended
                    is LogEvent.Failed -> LogPhase.Failed(event.failure)
                }
                if (phase.stopped) break
                event = events.tryReceive().getOrNull() ?: break
            }
            send(buffer.snapshot(phase))
            if (!phase.stopped) delay(batch)
        }
        events.cancel()
    }

    companion object {
        /** About ten snapshots a second: a log reads as live, and a burst costs a handful of list updates. */
        val BATCH: Duration = 100.milliseconds

        private const val EVENT_CAPACITY = 1_024
    }
}
