package io.github.johnnycube.poctos.domain.write

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.model.allows
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * One open write window. [session] tells two windows of the same cluster apart, so a ticket confirmed in a window that
 * closed does not carry over into the next one. [expiresAt] is a monotonic mark: changing the device clock does not
 * stretch a window.
 */
class OpenWindow private constructor(val session: Long, val expiresAt: ComparableTimeMark) {
    fun remaining(): Duration = (-expiresAt.elapsedNow()).coerceAtLeast(Duration.ZERO)

    val isExpired: Boolean get() = expiresAt.hasPassedNow()

    internal companion object {
        /** Only [WriteWindow] calls this. */
        fun issue(session: Long, expiresAt: ComparableTimeMark): OpenWindow = OpenWindow(session, expiresAt)
    }
}

/** What [WriteWindow.ticket] answered: a ticket, or why there is none. */
internal sealed interface Minted {
    class Issued(val ticket: WriteTicket) : Minted

    class Denied(val reason: NotSentReason, val failure: TalosFailure? = null) : Minted
}

/**
 * The write windows, one per cluster, as pock8s's. Every cluster counts as production, so every write
 * needs its cluster's window open (spec, "The write window").
 *
 * Only [OpenWriteWindow] opens one, with a proof of a fresh authentication that [verifier] redeems: [open] is internal,
 * and no feature can reach it. The verifier is fixed here, when the app's graph builds its one window, so no caller can
 * open a window with a verifier of its own. Closing is always allowed.
 *
 * The app's one write authority: only this class mints [WriteTicket]s ([ticket]), with itself as their issuer, and the
 * write channel's `MachineWrites` is built with the graph's window and refuses a ticket of any other ([WriteTicket.issuedBy]);
 * that identity is the guarantee. The window reads every input of a ticket itself: the cluster and its role from
 * [clusters], the graph's repository, and whether the confirmation is this write's and answers its friction, so a second
 * `SendMachineWrite` with a repository of its own cannot lower either. The private constructor is defence in depth (a
 * type alias cannot reach it; Metro's generated factory can, behind an error-level deprecation no module may suppress).
 * Tests build theirs through `domain-testing`'s `TestWriteAuthority` ([forTests]).
 *
 * The app passes a time source on `elapsedRealtimeNanos`, which counts deep sleep. Every window closes when the app goes
 * to the background or locks ([closeAll]), so it cannot stretch in use either. The state sits in [MutableStateFlow]s
 * and changes atomically, so any thread may call it.
 */
@SingleIn(AppScope::class)
@Inject
class WriteWindow private constructor(
    private val verifier: ReauthProofVerifier,
    private val clusters: ClusterRepository,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    val duration: Duration = WriteDecisions.WINDOW_DURATION,
    private val ticketLifetime: Duration = TICKET_LIFETIME,
) {
    /**
     * Set by [forTests] alone: the graph's window never mints through [ticketForTests], whoever opted in, and the write
     * channel's test entry builds a channel only on a window built so.
     */
    var builtForTests = false
        private set

    private val open = MutableStateFlow<Map<ClusterId, OpenWindow>>(emptyMap())
    private val sessions = MutableStateFlow(0L)
    private val epoch = MutableStateFlow(0L)

    /** Windows opened and not closed. One that ran out stays until the next read notices, so check [OpenWindow.isExpired]. */
    val windows: StateFlow<Map<ClusterId, OpenWindow>> = open.asStateFlow()

    /** Moves on every [closeAll]: a ticket confirmed before the app locked or went to the background is never sent after. */
    internal val lockEpoch: Long get() = epoch.value

    /**
     * Opens a window on [cluster] unless the app locked or went to the background since [epoch] was read: a proof given
     * before that must not open a window after it. Null then.
     */
    internal fun open(cluster: ClusterId, epoch: Long): OpenWindow? {
        if (lockEpoch != epoch) return null
        val window = OpenWindow.issue(sessions.incrementAndGet(), timeSource.markNow() + duration)
        open.update { it + (cluster to window) }
        // closeAll() moves the epoch before it clears the map: if it ran between the check and the update, undo.
        if (lockEpoch != epoch) {
            open.update { windows -> if (windows[cluster] === window) windows - cluster else windows }
            return null
        }
        return window
    }

    /** Whether [cluster] is stored: without its row no window stays open on it. */
    internal suspend fun knows(cluster: ClusterId): Boolean = clusters.find(cluster) != null

    /** Whether [proof] is a fresh authentication for [purpose], by the verifier fixed when this window was built. */
    internal suspend fun redeems(proof: ReauthProof, purpose: ReauthPurpose): Boolean = verifier.redeem(proof, purpose)

    /**
     * The ticket for [action] on [target] in [cluster], bound to the window open now and to the lock epoch, or why there
     * is none. Called once per confirmation, by `SendMachineWrite` alone. The window decides from its own reading: the
     * cluster and its certificate's role from [clusters], that [confirmation] was given for this very write (the cluster, the
     * machine and the action its sheet showed), and that it answers the action's friction; then it spends the confirmation, so
     * it never mints a second ticket.
     */
    internal suspend fun ticket(cluster: ClusterId, target: WriteTarget, action: MachineAction, confirmation: Confirmation): Minted {
        val config = clusters.find(cluster) ?: return Minted.Denied(NotSentReason.SESSION, TalosFailure.UnknownCluster(cluster))
        if (!config.identity.roles.allows(action.kind)) return Minted.Denied(NotSentReason.NOT_ALLOWED)
        val friction = WriteDecisions.friction(action.kind, target, config, clusters.observeAll().first())
        if (!confirmation.confirms(ShownWrite(cluster, target, action.kind), friction)) return Minted.Denied(NotSentReason.NOT_CONFIRMED)
        if (!confirmation.spend()) return Minted.Denied(NotSentReason.NOT_CONFIRMED)
        val window = current(cluster) ?: return Minted.Denied(NotSentReason.NO_WINDOW)
        return Minted.Issued(mint(cluster, MachineWrite(target.node, action), window.session, ConfirmedServer.of(config)))
    }

    /** Whether this window reads its clusters from [repository]; for the app's graph test. */
    fun readsClustersFrom(repository: ClusterRepository): Boolean = clusters === repository

    /**
     * A ticket for [write] straight from this window, without a role, a confirmation or an open window: the shape of a
     * forged ticket, bound to this window. For `domain-testing`'s `TestWriteAuthority` only, whose tests show that a
     * gateway of another window refuses it.
     */
    @SecondWriteAuthority
    suspend fun ticketForTests(cluster: ClusterId, write: MachineWrite): WriteTicket {
        check(builtForTests) { "Only a window built for tests mints without a confirmation." }
        val server = clusters.find(cluster)?.let(ConfirmedServer::of) ?: ConfirmedServer.NOWHERE
        return mint(cluster, write, current(cluster)?.session ?: NO_SESSION, server)
    }

    private fun mint(cluster: ClusterId, write: MachineWrite, session: Long, server: ConfirmedServer): WriteTicket =
        with(WriteTicket) { issueTicket(cluster, write, timeSource.markNow() + ticketLifetime, lockEpoch, session, server) }

    /** Why a ticket of [epoch] and window [session] may not go out now, or null when it may. */
    internal fun refusal(cluster: ClusterId, epoch: Long, session: Long): TicketRefusal? = when {
        lockEpoch != epoch -> TicketRefusal.LOCKED
        current(cluster)?.session != session -> TicketRefusal.WINDOW_CLOSED
        else -> null
    }

    fun close(cluster: ClusterId) {
        open.update { it - cluster }
    }

    /** The app went to the background or locks: every window closes, and every ticket confirmed before is void. */
    fun closeAll() {
        epoch.update { it + 1 }
        open.value = emptyMap()
    }

    fun remaining(cluster: ClusterId): Duration = current(cluster)?.remaining() ?: Duration.ZERO

    fun isOpen(cluster: ClusterId): Boolean = current(cluster) != null

    /** The window open now, or null. Drops one that ran out. */
    internal fun current(cluster: ClusterId): OpenWindow? {
        val window = open.value[cluster] ?: return null
        if (!window.isExpired) return window
        open.update { windows -> if (windows[cluster] === window) windows - cluster else windows }
        return null
    }

    private fun MutableStateFlow<Long>.incrementAndGet(): Long {
        while (true) {
            val before = value
            if (compareAndSet(before, before + 1)) return before + 1
        }
    }

    companion object {
        /** Long enough to send right after the confirmation, too short to keep a ticket for later. */
        val TICKET_LIFETIME: Duration = 15.seconds

        /** No window was open: a ticket of this session is refused as soon as it is claimed. */
        private const val NO_SESSION = -1L

        /** A window of its own with [verifier] and [clusters], for `domain-testing`'s `TestWriteAuthority` only. */
        @SecondWriteAuthority
        fun forTests(
            verifier: ReauthProofVerifier,
            clusters: ClusterRepository,
            timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
            duration: Duration = WriteDecisions.WINDOW_DURATION,
            ticketLifetime: Duration = TICKET_LIFETIME,
        ): WriteWindow = WriteWindow(verifier, clusters, timeSource, duration, ticketLifetime).also { it.builtForTests = true }
    }
}
