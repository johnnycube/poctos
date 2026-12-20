package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.data.talos.writes.TalosWriteChannels
import io.github.johnnycube.poctos.data.talos.writes.WriteConnection
import io.github.johnnycube.poctos.domain.model.AddressScope
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.LinkState
import io.github.johnnycube.poctos.domain.model.LoadAverage
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.MemoryUsage
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkAddress
import io.github.johnnycube.poctos.domain.model.NetworkLink
import io.github.johnnycube.poctos.domain.model.NodeIdentity
import io.github.johnnycube.poctos.domain.model.NodeName
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.ReportedServer
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.model.ServiceStatus
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.model.UnmetCondition
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.flatMap
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.poctos.domain.write.WriteWindow
import io.github.johnnycube.taloskmp.client.TalosClient
import io.github.johnnycube.taloskmp.client.TalosClientConfig
import io.github.johnnycube.taloskmp.client.TalosClients
import io.github.johnnycube.taloskmp.client.TalosEndpoint
import io.github.johnnycube.taloskmp.client.TalosException
import io.github.johnnycube.taloskmp.client.TalosIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import io.github.johnnycube.taloskmp.client.AddressScope as TalosAddressScope
import io.github.johnnycube.taloskmp.client.ClusterMember as TalosMember
import io.github.johnnycube.taloskmp.client.LinkOperationalState as TalosLinkState
import io.github.johnnycube.taloskmp.client.LogLimits as TalosLogLimits
import io.github.johnnycube.taloskmp.client.MachineStage as TalosStage
import io.github.johnnycube.taloskmp.client.MachineType as TalosMachineType
import io.github.johnnycube.taloskmp.client.ServiceHealth as TalosServiceHealth

/**
 * Builds cluster sessions on talos-kmp: mutual TLS through Bouncy Castle's JSSE, the cluster's pinned CA as the only
 * trust anchor, hostname verification on, and the client identity from the vault as PEM (decision 0001). The identity
 * is read only here, at the moment the session is built, and lives in the client until the session closes and the app
 * lets go of it; it is not overwritten (see `AppLock`).
 *
 * TLS 1.3 alone, as apid speaks it, holds with talos-kmp `v0.2.0`, the tag in `.github/talos-kmp-ref` that poctos
 * 0.1.1 is built against: the client offers no other version and refuses a server that answers with an older one
 * ([TalosFailure.TlsVersionUnsupported]). talos-kmp `v0.1.1`, which poctos 0.1.0 was built against, still offered
 * TLS 1.2 as well and has no such type.
 */
class TalosSessionFactory internal constructor(
    private val ioContext: CoroutineContext,
    private val callTimeout: Duration,
    /**
     * The app's one write channel, from its graph, built with its one write window: every session's `MachineWrites`
     * comes from it, so a ticket of any other window sends nothing. Null only for [readOnly]: then no
     * session sends a write at all.
     */
    private val channels: TalosWriteChannels?,
    private val newClient: (List<TalosEndpoint>, String, TalosIdentity, Duration) -> TalosClient,
) : ClusterSessionFactory {
    constructor(ioContext: CoroutineContext, channels: TalosWriteChannels, callTimeout: Duration = 10.seconds) :
        this(ioContext, callTimeout, channels, ::newTalosClient)

    /** Whether every session's `MachineWrites` comes from [channels]; for the app's graph test. */
    fun sendsThrough(channels: TalosWriteChannels): Boolean = this.channels === channels

    /** Whether every session's `MachineWrites` sends only the tickets [window] issued; for the app's graph test. */
    fun sendsOnlyTicketsOf(window: WriteWindow): Boolean = channels?.sendsOnlyTicketsOf(window) == true

    internal companion object {
        /**
         * Sessions without a write authority, whose `MachineWrites` refuses every ticket: for `MinifiedGatewayTest`'s
         * probe, which only reads and runs from the jar R8 shrinks, where no test fixture can build a window.
         */
        fun readOnly(ioContext: CoroutineContext, callTimeout: Duration = 10.seconds): TalosSessionFactory =
            TalosSessionFactory(ioContext, callTimeout, channels = null, ::newTalosClient)
    }

    override suspend fun create(
        cluster: TalosCluster,
        identity: suspend () -> Outcome<VaultSecret.TalosIdentity>,
    ): Outcome<ManagedClusterSession> {
        cluster.withoutUsableEndpoint?.let { return Outcome.Failure(it) }
        // The library refuses one kind of name that the domain takes (see HostSyntax.kt): left out like any other unusable one, and
        // named when nothing else is there. Passed on, it would fail the client and look like a fault of the identity.
        val endpoints = cluster.usableEndpoints.mapNotNull { text ->
            try {
                TalosEndpoint.parse(text)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        if (endpoints.isEmpty()) return Outcome.Failure(TalosFailure.InvalidEndpoint(cluster.usableEndpoints.first()))
        val pem = when (val read = identity()) {
            is Outcome.Failure -> return read
            is Outcome.Success -> read.value
        }
        var built: TalosClient? = null
        // detekt: the cancellation goes on, once the client is closed.
        @Suppress("SuspendFunSwallowedCancellation")
        return try {
            withContext(ioContext) {
                built = newClient(endpoints, cluster.caPem, TalosIdentity.Pem(pem.certificatePem, pem.privateKeyPem.reveal()), callTimeout)
            }
            val client = checkNotNull(built)
            // The channel checks every attempt against the cluster the ticket's user confirmed by what the library says it
            // sends: the endpoint of the attempt, from this client's own transports. Nothing reported here.
            val connection = TalosWriteConnection(client)
            Outcome.Success(TalosClusterSession(cluster.id, connection, ioContext, channels?.forCluster(cluster.id, connection)))
        } catch (e: CancellationException) {
            // A lock cancelled the open while the client was built: nobody would close it, and it holds the key.
            built?.close()
            throw e
        } catch (_: IllegalArgumentException) {
            // The message may describe the key; the failure must not.
            Outcome.Failure(TalosFailure.Unexpected("the stored identity or CA cannot be used"))
        }
    }
}

private fun newTalosClient(endpoints: List<TalosEndpoint>, ca: String, identity: TalosIdentity, timeout: Duration): TalosClient =
    TalosClients.create(endpoints, ca, identity) { timeouts(timeout) }

/**
 * The timeouts of a session's client. The one to connect is written out: the library's own follows the call timeout, and
 * with the app's 10 seconds it would be 3.3, which is less than phones had so far on a slow network. The library refuses
 * one that is not below the call timeout. Only tests set a call timeout that short; they get the library's own.
 */
internal fun TalosClientConfig.timeouts(call: Duration) {
    callTimeout = call
    if (CONNECT_TIMEOUT < call) connectTimeout = CONNECT_TIMEOUT
}

/** How long an address may take to connect, and again for the TLS handshake, before the next one is tried. */
private val CONNECT_TIMEOUT = 5.seconds

/** The writes of a session without a write channel ([TalosSessionFactory.readOnly]): no ticket sends anything. */
private object NoWrites : MachineWrites {
    override suspend fun send(ticket: WriteTicket): WriteResult = WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
}

/**
 * A session's client as the write channel sees it, with the gateway's one mapping of the library's failures. [close]
 * marks it closed before it closes the client, so a write that fails because of the close finds it closed.
 */
internal class TalosWriteConnection(override val client: TalosClient) : WriteConnection {
    override val closed = MutableStateFlow(false)

    override fun failure(error: TalosException): TalosFailure = TalosFailures.of(error)

    fun close() {
        closed.value = true
        client.close()
    }
}

/** One cluster's [TalosClient] behind the domain's `MachineApi`, every exception turned into a [TalosFailure]. */
internal class TalosClusterSession(
    override val clusterId: ClusterId,
    /** The session's client, which the write channel shares, and its closed flag. */
    private val connection: TalosWriteConnection,
    private val ioContext: CoroutineContext,
    /** The write channel's writes for this session: only tickets of the app's one window; nothing without a channel. */
    writes: MachineWrites?,
) : ManagedClusterSession {
    override val writes: MachineWrites = writes ?: NoWrites

    private val client: TalosClient = connection.client

    override fun close() = connection.close()

    /**
     * Every call but a log goes through here. A [node] the library cannot name is refused first: it would throw an
     * `IllegalArgumentException`, which is not caught, so a fault of our own in [block] stays visible.
     */
    private suspend fun <T> call(node: String?, block: suspend TalosClient.() -> T): Outcome<T> {
        if (!isAskable(node)) return Outcome.Failure(TalosFailure.UnaskableNode)
        return try {
            Outcome.Success(withContext(ioContext) { client.block() })
        } catch (e: TalosException) {
            Outcome.Failure(TalosFailures.of(e))
        }
    }

    /** Without a node the endpoint answers for itself. */
    private fun isAskable(node: String?): Boolean = node == null || NodeName.isAskable(node)

    override suspend fun members(node: String?): Outcome<List<ClusterMember>> = call(node) { clusterMembers(node).map { it.toDomain() } }

    override suspend fun version(node: String?): Outcome<TalosVersion> = call(node) {
        version(node).let { TalosVersion(it.tag, it.sha, it.os, it.arch, it.platform) }
    }

    /**
     * What the node says it is, from two of its own resources. The name is its `HostnameStatus` as cluster discovery
     * publishes it: the hostname, with the domain when one is set (`talos-cp-1.lan`), which is what the machine list
     * shows. The Hostname call would answer the short kernel name only. The type is its `MachineType` resource, whose
     * YAML spec is the type's name (`controlplane`, `worker`, `init`); a name it does not know is [MachineType.UNKNOWN].
     * A `HostnameStatus` that cannot be read is a failure, never a guess.
     */
    override suspend fun identity(node: String?): Outcome<NodeIdentity> = call(node) {
        val status = resource(HOSTNAME_STATUS_NAMESPACE, HOSTNAME_STATUS_TYPE, HOSTNAME_STATUS_ID, node).yamlSpec
        val type = resource(MACHINE_TYPE_NAMESPACE, MACHINE_TYPE_TYPE, MACHINE_TYPE_ID, node).yamlSpec.trim().trim('"')
        nameOf(status) to machineTypeOf(type)
    }.flatMap { (name, type) ->
        if (name == null) Outcome.Failure(TalosFailure.Protocol("unreadable HostnameStatus")) else Outcome.Success(NodeIdentity(name, type))
    }

    override suspend fun machineStatus(node: String?): Outcome<MachineStatus> = call(node) {
        machineStatus(node).let { status ->
            MachineStatus(status.stage.toDomain(), status.ready, status.unmetConditions.map { UnmetCondition(it.name, it.reason) })
        }
    }

    override suspend fun services(node: String?): Outcome<List<ServiceStatus>> = call(node) {
        services(node).map { ServiceStatus(it.id, it.state, it.health.toDomain(), it.healthMessage, it.lastHealthChange) }
    }

    override suspend fun memory(node: String?): Outcome<MemoryUsage> = call(node) {
        memory(node).let { MemoryUsage(it.totalBytes, it.availableBytes, it.freeBytes) }
    }

    override suspend fun loadAverage(node: String?): Outcome<LoadAverage> = call(node) {
        loadAverage(node).let { LoadAverage(it.load1, it.load5, it.load15) }
    }

    override suspend fun etcdMembers(node: String?): Outcome<List<EtcdMember>> = call(node) {
        etcdMembers(node).map { EtcdMember(it.id, it.hostname, it.isLearner, it.peerUrls, it.clientUrls) }
    }

    override suspend fun etcdStatus(node: String?): Outcome<EtcdMemberStatus> = call(node) {
        etcdStatus(node).let {
            EtcdMemberStatus(
                it.memberId,
                it.leaderId,
                it.dbSizeBytes,
                it.dbSizeInUseBytes,
                it.raftIndex,
                it.raftTerm,
                it.isLearner,
                it.errors,
            )
        }
    }

    override suspend fun disks(node: String?): Outcome<List<Disk>> = call(node) {
        disks(node).map { Disk(it.id, it.devPath, it.sizeBytes, it.model, it.serial, it.transport, it.readOnly, it.rotational, it.cdrom) }
    }

    override suspend fun networkLinks(node: String?): Outcome<List<NetworkLink>> = call(node) {
        networkLinks(node).map {
            NetworkLink(
                it.id,
                it.hardwareType,
                it.kind,
                it.hardwareAddress,
                it.mtu,
                it.operationalState.toDomain(),
                it.carrier,
                it.speedMegabits,
            )
        }
    }

    override suspend fun networkAddresses(node: String?): Outcome<List<NetworkAddress>> = call(node) {
        networkAddresses(node).map { NetworkAddress(it.address, it.linkName, it.scope.toDomain()) }
    }

    override suspend fun mounts(node: String?): Outcome<List<Mount>> = call(node) {
        mounts(node).map { Mount(it.id, it.source, it.target, it.filesystem, it.volumeId, it.readOnly, it.encrypted) }
    }

    override suspend fun kubernetesEndpoint(node: String?): Outcome<ReportedServer?> = call(node) {
        resources(KUBERNETES_NAMESPACE, KUBERNETES_ENDPOINTS_TYPE, node)
            .firstOrNull { it.metadata.id == KUBERNETES_ENDPOINTS_ID }
            ?.let { firstEndpointOf(it.yamlSpec) }
    }

    // talos-kmp's typed member has no port. The list, not one resource by its id: the id is a node's text, and may be blank.
    override suspend fun apiServerPort(node: String?, member: String): Outcome<Long?> = call(node) {
        resources(MEMBERS_NAMESPACE, MEMBERS_TYPE, node).firstOrNull { it.metadata.id == member }?.let { apiServerPortOf(it.yamlSpec) }
    }

    /**
     * Always followed. The lines are read on [ioContext] at the node's pace; talos-kmp keeps at most
     * [TalosLogLimits.DEFAULT_MAX_BUFFERED_BYTES] for a reader that is slower, drops the oldest beyond that and says how
     * many, which the domain shows as a gap. A line is cut at [TalosLogLimits.DEFAULT_MAX_LINE_BYTES], the longest line
     * the CRI writes. Every failure ends the flow as [LogEvent.Failed]; a cancellation is never caught.
     */
    override fun log(node: String?, source: LogSource, tailLines: Int): Flow<LogEvent> {
        if (!isAskable(node)) return flowOf(LogEvent.Failed(TalosFailure.UnaskableNode))
        val lines = try {
            when (source) {
                is LogSource.Service -> client.logs(source.id, node, follow = true, tailLines = tailLines)
                LogSource.Kernel -> client.dmesg(node, follow = true, onlyNew = tailLines == 0)
            }
        } catch (_: IllegalArgumentException) {
            // A blank id, which a node may list, or a negative tail, refused before any call.
            return flowOf(LogEvent.Failed(TalosFailure.Unexpected("this log cannot be asked for")))
        }
        return lines
            .map<_, LogEvent> { LogEvent.Line(LogLine(it.text, it.truncated, it.skippedBefore)) }
            // A followed log has no end of its own: the node ended the call, as at a restart of the service or of apid.
            .onCompletion { cause -> if (cause == null) emit(LogEvent.Ended) }
            .catch { e -> if (e is TalosException) emit(LogEvent.Failed(TalosFailures.of(e))) else throw e }
            .flowOn(ioContext)
    }

    private fun TalosMember.toDomain() = ClusterMember(
        id = id,
        hostname = hostname,
        machineType = when (machineType) {
            TalosMachineType.INIT -> MachineType.INIT
            TalosMachineType.CONTROL_PLANE -> MachineType.CONTROL_PLANE
            TalosMachineType.WORKER -> MachineType.WORKER
            TalosMachineType.UNKNOWN -> MachineType.UNKNOWN
        },
        addresses = addresses,
        operatingSystem = operatingSystem,
    )

    // With an else, not by name: talos-kmp may add a constant in a minor release.
    private fun TalosStage.toDomain(): MachineStage = when (this) {
        TalosStage.BOOTING -> MachineStage.BOOTING
        TalosStage.INSTALLING -> MachineStage.INSTALLING
        TalosStage.MAINTENANCE -> MachineStage.MAINTENANCE
        TalosStage.RUNNING -> MachineStage.RUNNING
        TalosStage.REBOOTING -> MachineStage.REBOOTING
        TalosStage.SHUTTING_DOWN -> MachineStage.SHUTTING_DOWN
        TalosStage.RESETTING -> MachineStage.RESETTING
        TalosStage.UPGRADING -> MachineStage.UPGRADING
        else -> MachineStage.UNKNOWN
    }

    private fun TalosServiceHealth.toDomain(): ServiceHealth = when (this) {
        TalosServiceHealth.HEALTHY -> ServiceHealth.HEALTHY
        TalosServiceHealth.UNHEALTHY -> ServiceHealth.UNHEALTHY
        else -> ServiceHealth.UNKNOWN
    }

    private fun TalosLinkState.toDomain(): LinkState = when (this) {
        TalosLinkState.UP -> LinkState.UP
        TalosLinkState.DOWN -> LinkState.DOWN
        TalosLinkState.LOWER_LAYER_DOWN -> LinkState.LOWER_LAYER_DOWN
        TalosLinkState.DORMANT -> LinkState.DORMANT
        TalosLinkState.TESTING -> LinkState.TESTING
        TalosLinkState.NOT_PRESENT -> LinkState.NOT_PRESENT
        TalosLinkState.UNKNOWN -> LinkState.UNKNOWN
    }

    private fun TalosAddressScope.toDomain(): AddressScope = when (this) {
        TalosAddressScope.GLOBAL -> AddressScope.GLOBAL
        TalosAddressScope.SITE -> AddressScope.SITE
        TalosAddressScope.LINK -> AddressScope.LINK
        TalosAddressScope.HOST -> AddressScope.HOST
        TalosAddressScope.NOWHERE -> AddressScope.NOWHERE
        TalosAddressScope.UNKNOWN -> AddressScope.UNKNOWN
    }
}

private const val HOSTNAME_STATUS_NAMESPACE = "network"
private const val HOSTNAME_STATUS_TYPE = "HostnameStatuses.net.talos.dev"
private const val HOSTNAME_STATUS_ID = "hostname"

/**
 * The node's name as cluster discovery publishes it, from the YAML spec of its `HostnameStatus` (`hostname`,
 * `domainname`): `hostname.domainname` when the domain is set, as Talos's `FQDN()`, else the hostname. Null for a spec
 * this does not read exactly: one without `hostname`, a nested or multi-line value, an escape in a quoted one.
 */
internal fun nameOf(spec: String): String? {
    val fields = mutableMapOf<String, String>()
    for (line in spec.lines()) {
        if (line.isBlank()) continue
        val (name, value) = yamlField(line) ?: return null
        fields[name] = value
    }
    val hostname = fields["hostname"] ?: return null
    val domain = fields["domainname"].orEmpty()
    return if (domain.isEmpty() || hostname.isEmpty()) hostname else "$hostname.$domain"
}

/** A line `name: value` of a flat YAML mapping; null for any other line and for a value [yamlScalar] does not read. */
internal fun yamlField(line: String): Pair<String, String>? {
    val field = YAML_FIELD.matchEntire(line) ?: return null
    return field.groupValues[1] to (yamlScalar(field.groupValues[2]) ?: return null)
}

private val YAML_FIELD = Regex("""^([A-Za-z]+):[ \t]*(.*?)[ \t]*$""")

/** A one-line YAML scalar as Go's YAML writes a name: plain, or quoted when it would otherwise read as something else. */
private fun yamlScalar(text: String): String? = when {
    text.length >= 2 && text.startsWith('"') && text.endsWith('"') ->
        text.substring(1, text.length - 1).takeUnless { '"' in it || '\\' in it }
    text.length >= 2 && text.startsWith('\'') && text.endsWith('\'') ->
        text.substring(1, text.length - 1).let { inner -> inner.replace("''", "'").takeUnless { inner.replace("''", "").contains('\'') } }
    text.isEmpty() -> ""
    text.first() in "\"'[]{}&*!|>%@`#," || " #" in text || ": " in text -> null
    else -> text
}

private const val MACHINE_TYPE_NAMESPACE = "config"
private const val MACHINE_TYPE_TYPE = "MachineTypes.config.talos.dev"
private const val MACHINE_TYPE_ID = "machine-type"

/** The YAML spec of a node's `MachineType` resource, as Talos names the types (`machine.Type.String()`). */
internal fun machineTypeOf(spec: String): MachineType = when (spec) {
    "init" -> MachineType.INIT
    "controlplane" -> MachineType.CONTROL_PLANE
    "worker" -> MachineType.WORKER
    else -> MachineType.UNKNOWN
}

/** The one mapping of talos-kmp's exceptions to the domain's failures. Server texts are capped; they are shown as untrusted. */
internal object TalosFailures {
    private const val MAX_MESSAGE = 300

    /** talos-kmp hands over at most 16 names of a certificate; so does the gateway, whatever the library does. */
    private const val MAX_NAMES = 16

    /** The longest DNS name; a longer name is no name, and is cut. */
    private const val MAX_NAME = 253

    fun of(e: TalosException): TalosFailure = when (e) {
        // Before Unavailable, which it extends: talos-kmp reports it when no endpoint answered and one of them spoke an
        // older TLS, because that is a setup to fix and says more than an endpoint out of reach.
        is TalosException.TlsVersionUnsupported -> TalosFailure.TlsVersionUnsupported(everyEndpointFailedAs(e), cap(e.message))
        // Also before Unavailable: talos-kmp reports it when no endpoint answered and none spoke an older TLS. The names
        // are the server certificate's: bounded here, drawn as untrusted text.
        is TalosException.ServerNameMismatch -> TalosFailure.ServerNameMismatch(
            e.endpoint.host,
            e.certificateNames.take(MAX_NAMES).map { cap(it, MAX_NAME) },
            everyEndpointFailedAs(e),
        )
        is TalosException.Unavailable -> TalosFailure.Unreachable(cap(e.message))
        is TalosException.Unauthenticated -> TalosFailure.Unauthenticated
        is TalosException.PermissionDenied -> TalosFailure.PermissionDenied(cap(e.message))
        // Before NotFound, which it extends: a type of another Talos version, not a missing resource.
        is TalosException.UnknownResourceType -> TalosFailure.UnknownResourceType(cap(e.type))
        is TalosException.NotFound -> TalosFailure.NotFound(cap(e.message))
        is TalosException.DeadlineExceeded -> TalosFailure.Timeout
        is TalosException.Failed -> TalosFailure.Server(e.status, cap(e.message))
        is TalosException.Protocol -> TalosFailure.Protocol(cap(e.message))
        // Only a write (reboot, shutdown) ends this way, and the write channel catches it first: it is
        // `WriteResult.Unknown`, never a failure. Mapped here only so the mapping stays total.
        is TalosException.UnknownOutcome -> TalosFailure.Protocol(cap(e.message))
        // The same: only a write's check refuses, and the channel catches it first (`WriteResult.NotSent`).
        is TalosException.NotSent -> TalosFailure.Unexpected("the write was not sent")
    }

    /**
     * Whether no other endpoint failed for another reason: talos-kmp keeps their failures as suppressed exceptions of
     * the one it reports. With kotlinx.coroutines' debug mode (assertions on) the exception that arrives may be its copy,
     * with the one thrown as its cause and the suppressed ones there.
     */
    private inline fun <reified T : TalosException> everyEndpointFailedAs(e: T): Boolean =
        generateSequence<Throwable>(e) { it.cause as? T }
            .flatMap { it.suppressed.asSequence() }
            .all { it is T }

    private fun cap(message: String?, max: Int = MAX_MESSAGE): String = message.orEmpty().let {
        if (it.length >
            max
        ) {
            it.take(max) + "…"
        } else {
            it
        }
    }
}
