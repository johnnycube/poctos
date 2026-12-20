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
 * The app's write channel: the only code that sends a write to a Talos node, and the only module that declares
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
    /**
     * True once the session closed, set before its client closes. It stops changing then. A write that the close cut
     * short says so: an unknown outcome as `SESSION_CLOSED`, or not sent when the library had sent nothing.
     */
    val closed: StateFlow<Boolean>

    /** The session's client. */
    val client: TalosClient

    /** The domain's failure for [error] (the gateway's `TalosFailures`). */
    fun failure(error: TalosException): TalosFailure
}

/**
 * What the user sees when talos-kmp's path guard refused to send a write (`TalosFenceRefusedException`, a fault of the
 * library): nothing went out.
 */
internal val LIBRARY_REFUSED: TalosFailure = TalosFailure.Unexpected(
    "talos-kmp refused to send the write, a fault of the library; nothing was sent",
)

/** The action log's word for [LIBRARY_REFUSED]. */
internal const val LIBRARY_REFUSED_DETAIL = "LIBRARY_REFUSED"
