package io.github.johnnycube.poctos.domain.port

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.LoadAverage
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.MemoryUsage
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkAddress
import io.github.johnnycube.poctos.domain.model.NetworkLink
import io.github.johnnycube.poctos.domain.model.NodeIdentity
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.ReportedServer
import io.github.johnnycube.poctos.domain.model.ServiceStatus
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.write.WriteTicket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The read calls of the Talos API, one node per call: [node] names it by address or hostname as `talosctl --nodes`
 * does; null asks the endpoint itself. There is no fan-out over several nodes on purpose: it would hide which node
 * failed, and every screen shows a failure where it happened.
 */
interface MachineApi {
    /** The cluster's machines from discovery, as [node] knows them (`talosctl get members`). */
    suspend fun members(node: String?): Outcome<List<ClusterMember>>

    suspend fun version(node: String?): Outcome<TalosVersion>

    /**
     * What [node] says it is: its own hostname and machine type, not discovery's record of it. A write checks these
     * against what the user confirmed, since discovery is published by the machines themselves and an address can
     * belong to another machine by now.
     */
    suspend fun identity(node: String?): Outcome<NodeIdentity>

    suspend fun machineStatus(node: String?): Outcome<MachineStatus>

    suspend fun services(node: String?): Outcome<List<ServiceStatus>>

    suspend fun memory(node: String?): Outcome<MemoryUsage>

    suspend fun loadAverage(node: String?): Outcome<LoadAverage>

    /** Control plane nodes only. */
    suspend fun etcdMembers(node: String?): Outcome<List<EtcdMember>>

    /** Control plane nodes only. */
    suspend fun etcdStatus(node: String?): Outcome<EtcdMemberStatus>

    /**
     * The disks (`talosctl get disks`). Like the three calls after it, it reads a resource type, which a node of another
     * Talos version may not have: `UnknownResourceType` then.
     */
    suspend fun disks(node: String?): Outcome<List<Disk>>

    /** The network links (`talosctl get links`). */
    suspend fun networkLinks(node: String?): Outcome<List<NetworkLink>>

    /** The addresses (`talosctl get addresses`). */
    suspend fun networkAddresses(node: String?): Outcome<List<NetworkAddress>>

    /** The mounts of the volumes (`talosctl get mountstatus`). */
    suspend fun mounts(node: String?): Outcome<List<Mount>>

    /**
     * The cluster's Kubernetes endpoint as [node] names it: the first entry, as sent, of what KubePrism balances over
     * (`talosctl get kubeprismendpoints`), which Talos writes first and keeps with KubePrism off. Null when the node has no
     * such list, an empty one, or one that cannot be read.
     */
    suspend fun kubernetesEndpoint(node: String?): Outcome<ReportedServer?>

    /**
     * The port of the API server on the machine with the [ClusterMember.id] [member], as discovery on [node] knows it; null
     * when discovery names none, as for a worker.
     */
    suspend fun apiServerPort(node: String?, member: String): Outcome<Long?>

    /**
     * The log [source] of [node], followed (`talosctl logs -f`, `talosctl dmesg -f`): a cold flow that asks when it is
     * collected and ends the call when its collector is cancelled. It delivers lines and then at most one
     * [LogEvent.Ended] or [LogEvent.Failed]; it never throws a failure. The one exception to "pull, not watch": a log
     * has no answer to pull, only lines as they are written.
     *
     * [tailLines] is how a service log starts: with its last so many lines, or with new lines only for 0. The kernel
     * log starts with what its buffer holds, or with new messages only for 0.
     */
    fun log(node: String?, source: LogSource, tailLines: Int): Flow<LogEvent>
}

/** One live connection to a cluster's endpoints with its client identity. */
interface ClusterSession : MachineApi {
    val clusterId: ClusterId

    /** The writes. Only `SendMachineWrite` reaches them (`WriteGateArchitectureTest`). */
    val writes: MachineWrites
}

/**
 * The two writes of the Talos API that poctos makes (spec, "Writes"): reboot and shutdown. Every function takes a [WriteTicket], which only the write window
 * mints after a confirmation, so the port cannot be called around it. The adapter claims the ticket before anything
 * else and sends exactly the write [WriteTicket.claim] returns, to that one node; a ticket that was used, ran out, lost
 * its window or the lock state it was confirmed in, or names another cluster, is [WriteResult.NotSent] with
 * [io.github.johnnycube.poctos.domain.model.NotSentReason.TICKET_REFUSED], and nothing goes out; a ticket that stops
 * holding after the claim, before the write leaves, is
 * [io.github.johnnycube.poctos.domain.model.NotSentReason.LAPSED]. It never repeats a write.
 */
interface MachineWrites {
    suspend fun send(ticket: WriteTicket): WriteResult
}

/** A session as its owner sees it. Only `ClusterSessions` closes sessions. */
interface ManagedClusterSession : ClusterSession {
    /** Closes the connections and drops the decrypted identity. */
    fun close()
}

/**
 * Builds the session of one cluster: the gateway's TLS client with the cluster's pinned CA and the identity from the
 * vault. [identity] reads the vault entry; it is called only by factories that need it (the demo cluster has no entry
 * and never asks for one). The domain has already checked the vault state and the local network permission.
 */
fun interface ClusterSessionFactory {
    suspend fun create(cluster: TalosCluster, identity: suspend () -> Outcome<VaultSecret.TalosIdentity>): Outcome<ManagedClusterSession>
}

/**
 * The live sessions, at most a few, least recently used closed first. The domain implementation is
 * `DefaultClusterSessions`.
 */
interface ClusterSessions {
    /** Live sessions, most recently used first. */
    val live: StateFlow<List<ClusterSession>>

    /**
     * Moves whenever a screen should load again without being asked: after an unlock, and after the local network
     * permission changed. Screens reload on every move, so they recover from a lock by themselves.
     */
    val revision: StateFlow<Long>

    /**
     * Returns the live session or opens one. Fails before any credential is read: `UnknownCluster`, `VaultLocked` (also
     * between [disposeAll] and [resume]), `LocalNetworkDenied`; then whatever building the session fails with.
     */
    suspend fun open(id: ClusterId): Outcome<ClusterSession>

    /** Closes the session of [id]: removal of the cluster. */
    suspend fun dispose(id: ClusterId)

    /** Moves [revision], so screens load again: something that decided the gate changed. */
    suspend fun renew()

    /**
     * Runs [work] of a screen until it is done or the app locks. [disposeAll] cancels it first, within its call, so
     * nothing a call answers after the lock reaches the screen, and a call that the closing session would fail is not
     * shown as a failure. While locked, also in a new process before the first [resume], [work] does not start; the
     * unlock moves [revision], and the screen loads again.
     */
    suspend fun whileUnlocked(work: suspend CoroutineScope.() -> Unit)

    /**
     * On lock: cancels the work of [whileUnlocked], then closes every session and refuses [open] with `VaultLocked`
     * until [resume].
     */
    suspend fun disposeAll()

    /** After unlock: sessions open again, and [revision] moves so every screen reloads. */
    suspend fun resume()
}
