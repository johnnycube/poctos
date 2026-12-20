package io.github.johnnycube.poctos.domain.usecase.write

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.allows
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPrompt
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** How asking for a write window ended. */
sealed interface WindowRequest {
    data class Opened(val remaining: Duration) : WindowRequest

    /** The user dismissed the prompt, or the app locked or went to the background meanwhile: nothing to say. */
    data object Cancelled : WindowRequest

    /** The proof was refused: used, stale or for another purpose. Ask again. */
    data object ProofRejected : WindowRequest

    /** The certificate's role allows none of the writes: a window would open nothing. */
    data object NotAllowed : WindowRequest

    data class Failed(val failure: TalosFailure) : WindowRequest
}

/**
 * Opens a cluster's write window (spec, "The write window"): a fresh strong authentication for exactly this cluster,
 * then [OpenWriteWindow] with its proof. The lock epoch is read before the prompt, so a lock or a trip to the background
 * while the prompt is up leaves the window closed, whatever the prompt answers.
 */
@Inject
class RequestWriteWindow(
    private val clusters: ClusterRepository,
    private val window: WriteWindow,
    private val prompt: ReauthPrompt,
    private val openWriteWindow: OpenWriteWindow,
) {
    suspend operator fun invoke(cluster: ClusterId): WindowRequest {
        val config = clusters.find(cluster) ?: return WindowRequest.Failed(TalosFailure.UnknownCluster(cluster))
        if (MachineActionKind.entries.none { config.identity.roles.allows(it) }) return WindowRequest.NotAllowed
        val epoch = window.lockEpoch
        val proof = when (val answer = prompt.authenticate(ReauthPurpose.OpenWriteWindow(cluster))) {
            is Outcome.Success -> answer.value
            is Outcome.Failure ->
                return if (answer.failure ==
                    TalosFailure.AuthenticationCancelled
                ) {
                    WindowRequest.Cancelled
                } else {
                    WindowRequest.Failed(answer.failure)
                }
        }
        return when (val opened = openWriteWindow(cluster, proof, epoch)) {
            is OpenWriteWindow.Result.Opened -> WindowRequest.Opened(opened.window.remaining())
            OpenWriteWindow.Result.ProofRejected -> WindowRequest.ProofRejected
            OpenWriteWindow.Result.Interrupted -> WindowRequest.Cancelled
        }
    }
}

/** Closes a cluster's write window early. Always allowed. A write already sent goes on. */
@Inject
class CloseWriteWindow(private val window: WriteWindow) {
    operator fun invoke(cluster: ClusterId) {
        window.close(cluster)
    }
}

/** The time left in every open window, for the cluster chip's countdown. Ticks once a second while one is open. */
@Inject
class ObserveWriteWindows(private val window: WriteWindow) {
    operator fun invoke(): Flow<Map<ClusterId, Duration>> = countdown(window)
}

/** What a cluster's certificate may write, and the time left in its window (null when closed). [cluster] is its name. */
data class WriteAccess(val cluster: String, val roles: List<String>, val allowed: Set<MachineActionKind>, val windowLeft: Duration?) {
    val windowOpen: Boolean get() = windowLeft != null

    /** Whether the role allows any write at all: without, no window is offered. */
    val any: Boolean get() = allowed.isNotEmpty()
}

/** The machine's Actions: the role's rights and the window, as they change. Null while the cluster is not stored. */
@Inject
class ObserveWriteAccess(private val clusters: ClusterRepository, private val window: WriteWindow) {
    operator fun invoke(cluster: ClusterId): Flow<WriteAccess?> = combine(
        clusters.observeAll().map { all -> all.firstOrNull { it.id == cluster } },
        countdown(window).map { it[cluster] },
    ) { stored, left ->
        stored?.let {
            WriteAccess(it.name, it.identity.roles.names, MachineActionKind.entries.filter(it.identity.roles::allows).toSet(), left)
        }
    }.distinctUntilChanged()
}

/** Wakes when the shortest countdown shows its next second, so a countdown never shows a second twice. */
@OptIn(ExperimentalCoroutinesApi::class)
private fun countdown(window: WriteWindow): Flow<Map<ClusterId, Duration>> = window.windows.transformLatest { open ->
    while (true) {
        val left = open.keys.associateWith { window.remaining(it) }.filterValues { it > Duration.ZERO }
        emit(left)
        if (left.isEmpty()) break
        val next = left.values.min().let { it - it.inWholeSeconds.seconds }.takeIf { it > Duration.ZERO } ?: 1.seconds
        delay(next)
    }
}.distinctUntilChanged()
