package io.github.johnnycube.poctos.data.talos.writes

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.write.WriteWindow
import io.github.johnnycube.taloskmp.client.TalosClient
import io.github.johnnycube.taloskmp.client.TalosException
import kotlin.coroutines.CoroutineContext

/**
 * The app's write channel (M4-5): the only code that sends a write to a Talos node. The app's graph builds one, a
 * singleton with its one [WriteWindow] (spec, "The write channel"), and hands it to the gateway, whose sessions take their
 * `MachineWrites` from [forCluster]. The constructor is private and Metro builds it: a second channel needs Metro's
 * generated factory, behind an error-level deprecation whose suppression the domain's `WriteGateArchitectureTest`
 * refuses, or [forTests], which takes only a window a test built. Outside this module only the graph names the type
 * other than as a type (`onlyTheGraphBuildsTheGateway`).
 *
 * Every send takes three steps before the call: the ticket must be one the graph's window issued
 * ([io.github.johnnycube.poctos.domain.write.WriteTicket.issuedBy]); its write is taken once
 * ([io.github.johnnycube.poctos.domain.write.WriteTicket.takeSend]) and must be for the session's cluster; and the
 * endpoints and CA the gateway reports for the session's client must be the ones the user confirmed
 * ([io.github.johnnycube.poctos.domain.write.WriteTicket.server], [ConnectedClient]), with
 * [io.github.johnnycube.poctos.domain.write.WriteTicket.stillAllowed] asked right before the call. A ticket of any other
 * window sends nothing; a report of another cluster sends nothing and says so
 * ([io.github.johnnycube.poctos.domain.model.NotSentReason.SERVER_CHANGED]). Until step A3 that report is the gateway's,
 * not the client's.
 */
@SingleIn(AppScope::class)
@Inject
class TalosWriteChannels private constructor(private val window: WriteWindow) {
    /** The writes of one session of [cluster], over its [connection], called on [ioContext]. */
    fun forCluster(cluster: ClusterId, connection: WriteConnection, ioContext: CoroutineContext): MachineWrites =
        TalosMachineWrites(cluster, connection, ioContext, window)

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
 * A session's connection as the write channel sees it: its client, the cluster that client was built for, and the
 * gateway's one mapping of the library's failures. The channel holds no credential of its own.
 */
interface WriteConnection {
    /**
     * The session's client and what the gateway says it reaches: the endpoints it tries and the fingerprint of the CA it
     * trusts, computed from the CA certificate the client was built with. The library's client does not say, so in step
     * A2 the channel checks this report, not the client; step A3 binds the check to the library's `OutgoingWrite`.
     */
    val client: ConnectedClient

    /** The domain's failure for [error] (the gateway's `TalosFailures`). */
    fun failure(error: TalosException): TalosFailure
}

/**
 * A session's client with the gateway's report of where it goes: [endpoints] and the fingerprint of the CA it trusts.
 * The constructor is public, so the report is the gateway's word, not the client's: an accepted limit of step A2, which
 * step A3 ends by reading the server from the library's `OutgoingWrite`.
 */
class ConnectedClient(val client: TalosClient, val endpoints: List<String>, val caFingerprint: CaFingerprint)
