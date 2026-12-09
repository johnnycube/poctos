package io.github.johnnycube.poctos.data.talos.writes

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.write.WriteWindow
import io.github.johnnycube.taloskmp.client.TalosClient
import io.github.johnnycube.taloskmp.client.TalosException
import kotlinx.coroutines.flow.StateFlow

/**
 * The app's write channel (M4-5): the only code that sends a write to a Talos node, and the only module that declares
 * talos-kmp's writes artifact. The app's graph builds one, a singleton with its one [WriteWindow] (spec, "The write
 * channel"), and hands it to the gateway, whose sessions take their `MachineWrites` from [forCluster]. The constructor is
 * private and Metro builds it: a second channel needs Metro's generated factory, behind an error-level deprecation whose
 * suppression the domain's `WriteGateArchitectureTest` refuses, or [forTests], which takes only a window a test built.
 * Outside this module only the graph names the type other than as a type (`onlyTheGraphBuildsTheGateway`).
 *
 * Every send takes its steps in this order: the ticket must be one the graph's window issued
 * ([io.github.johnnycube.poctos.domain.write.WriteTicket.issuedBy]); its write is taken once
 * ([io.github.johnnycube.poctos.domain.write.WriteTicket.takeSend]) and must be for the session's cluster; then the
 * library's writer sends it with a [TicketCheck], which talos-kmp asks right before every endpoint attempt leaves: the
 * attempt's endpoint must be one the user confirmed, the write exactly the confirmed one, and the ticket still good. A
 * ticket of any other window sends nothing; an attempt to another cluster sends nothing and says so
 * ([io.github.johnnycube.poctos.domain.model.NotSentReason.SERVER_CHANGED]).
 */
@SingleIn(AppScope::class)
@Inject
class TalosWriteChannels private constructor(private val window: WriteWindow) {
    /** The writes of one session of [cluster], over its [connection]. */
    fun forCluster(cluster: ClusterId, connection: WriteConnection): MachineWrites = TalosMachineWrites(cluster, connection, window)

    /** Whether this channel sends only the tickets [window] issued; for the app's graph test. */
    fun sendsOnlyTicketsOf(window: WriteWindow): Boolean = this.window === window

    companion object {
        /**
         * A channel on [window], a window a test built (`domain-testing`'s `TestWriteAuthority`), for the tests of the
         * gateway and of this module. It refuses any other window, the graph's included: the app gets its one channel
         * from its graph.
         */
        fun forTests(window: WriteWindow): TalosWriteChannels {
            check(window.builtForTests) { "Only a window built for tests gets a channel outside the app's graph." }
            return TalosWriteChannels(window)
        }
    }
}

/**
 * A session's connection as the write channel sees it: its client and the gateway's one mapping of the library's
 * failures. The channel holds no credential of its own, and takes no word of the gateway's about where the client goes:
 * talos-kmp names the endpoint of every attempt to the channel's check (`OutgoingWrite.endpoint`).
 */
interface WriteConnection {
    /** True once the session closed, set before its client closes. It stops changing then. */
    val closed: StateFlow<Boolean>

    /** The session's client. */
    val client: TalosClient

    /** The domain's failure for [error] (the gateway's `TalosFailures`). */
    fun failure(error: TalosException): TalosFailure
}

/**
 * Why talos-kmp failed a write with an `IllegalStateException`. talos-kmp 0.3.0 throws it for a fault of the library:
 * its transport refused a request its writer should not have made, and nothing was sent. A client closed during a
 * write ends it as `TalosException.UnknownOutcome` or `TalosException.Unavailable` instead (its `TalosWriter`
 * contract). The session closes its client on a lock, an eviction or a removal, though, and an exception that comes
 * out of a closed session is not taken as proof that nothing left (A3 review M2): the same two outcomes as in pock8s,
 * whose kube-kmp does throw `IllegalStateException` for a client closed during the call.
 */
internal enum class LibraryFault {
    /** The session closed while the call was out: the write may have been applied. */
    CLOSED_IN_FLIGHT,

    /** The library refused the call: nothing was sent. Never tried again. */
    REFUSED,
}

/**
 * Tells the two [LibraryFault]s apart by the session's own state after the call failed. The one place that decides it:
 * when talos-kmp types the in-flight outcome, as kube-kmp does with its M3 on feat/writes-l1, this function and the
 * catch that calls it change. A client the session closed before the call counts as in flight too, which errs on the
 * side of "look at the node".
 */
internal fun WriteConnection.libraryFault(): LibraryFault =
    if (closed.value) LibraryFault.CLOSED_IN_FLIGHT else LibraryFault.REFUSED

/** What the user sees when talos-kmp refused to send a write (a fault of the library): nothing went out. */
internal val LIBRARY_REFUSED: TalosFailure = TalosFailure.Unexpected("talos-kmp refused to send the write, a fault of the library; nothing was sent")

/** The action log's word for [LIBRARY_REFUSED]. */
internal const val LIBRARY_REFUSED_DETAIL = "LIBRARY_REFUSED"
