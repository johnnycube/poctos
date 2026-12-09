package io.github.johnnycube.poctos.data.talos.writes

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.write.WriteWindow
import io.github.johnnycube.taloskmp.client.TalosClient
import io.github.johnnycube.taloskmp.client.TalosException
import kotlin.coroutines.CoroutineContext

/**
 * The app's write channel (M4-5): the only code that sends a write to a Talos node. The app's graph builds one, with its
 * one [WriteWindow], and hands it to the gateway, whose sessions take their `MachineWrites` from [forCluster]; nothing
 * else builds one (the domain's `WriteGateArchitectureTest`).
 *
 * Every send takes three steps before the call: the ticket must be one the graph's window issued
 * ([io.github.johnnycube.poctos.domain.write.WriteTicket.issuedBy]); its write is taken once
 * ([io.github.johnnycube.poctos.domain.write.WriteTicket.takeSend]) and must be for the session's cluster; and the
 * client must be one of the cluster the user confirmed ([io.github.johnnycube.poctos.domain.write.WriteTicket.server]),
 * with [io.github.johnnycube.poctos.domain.write.WriteTicket.stillAllowed] asked right before the call. A ticket of any
 * other window and a client of any other cluster send nothing.
 */
class TalosWriteChannels private constructor(private val window: WriteWindow) {
    /** The writes of one session of [cluster], over its [connection], called on [ioContext]. */
    fun forCluster(cluster: ClusterId, connection: WriteConnection, ioContext: CoroutineContext): MachineWrites =
        TalosMachineWrites(cluster, connection, ioContext, window)

    /** Whether this channel sends only the tickets [window] issued; for the app's graph test. */
    fun sendsOnlyTicketsOf(window: WriteWindow): Boolean = this.window === window

    companion object {
        /** The app's graph calls this once, with its one window. */
        fun create(window: WriteWindow): TalosWriteChannels = TalosWriteChannels(window)
    }
}

/**
 * A session's connection as the write channel sees it: its client, the cluster that client was built for, and the
 * gateway's one mapping of the library's failures. The channel holds no credential of its own.
 */
interface WriteConnection {
    /**
     * The session's client and what it reaches: the endpoints it tries and the fingerprint of the one CA it trusts. In
     * step A2 the gateway reports the cluster it built the client from, as the library's client does not say; step A3
     * reads them from the library's outgoing write.
     */
    val client: ConnectedClient

    /** The domain's failure for [error] (the gateway's `TalosFailures`). */
    fun failure(error: TalosException): TalosFailure
}

class ConnectedClient(val client: TalosClient, val endpoints: List<String>, val caFingerprint: CaFingerprint)
