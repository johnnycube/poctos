package io.github.johnnycube.poctos.domain.session

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.EndpointAddress
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The session registry. Every session passes the gate here before any credential is read, in this order: the cluster
 * exists; the app is not locked (between `LockApp` and `UnlockApp` nothing opens, not even in the moment between closing
 * the sessions and locking the vault); the vault is unlocked; every endpoint is an address, as the import asks too, so that
 * nothing looks up a text that is none; the local network permission allows every endpoint that is on the local network (Android 17). Only then does the factory read the identity from the vault and build the client.
 *
 * A lock cancels the screens' work ([whileUnlocked]) before it closes anything: the calls end while their sessions are
 * still open. An [open] that holds the registry is cancelled too and lets go of it once its running step returns, and
 * the lock waits that long: a vault read decrypts on the IO dispatcher, briefly; a name lookup of the local network
 * check blocks in `getaddrinfo`, which neither the cancellation nor Android's 3 s resolve timeout interrupts, so it
 * holds the lock until the platform's resolver answers or gives up. A new process starts locked: no work runs before
 * the first [resume].
 *
 * At most [maxLive] sessions stay open, least recently used closed first: switching between a few clusters does not
 * reconnect, and a phone does not keep connections to every cluster it knows.
 */
@Inject
@SingleIn(AppScope::class)
class DefaultClusterSessions(
    private val factory: ClusterSessionFactory,
    private val clusters: ClusterRepository,
    private val vault: CredentialVault,
    private val localNetwork: CheckLocalNetwork,
) : ClusterSessions {
    private val maxLive: Int = MAX_LIVE
    private val mutex = Mutex()
    private val sessions = MutableStateFlow<List<ManagedClusterSession>>(emptyList())
    private val mutableRevision = MutableStateFlow(0L)
    private var suspended = false
    private val work = UnlockedWork(unlocked = false)

    override val live: StateFlow<List<ClusterSession>> = sessions.asStateFlow()

    override val revision: StateFlow<Long> = mutableRevision.asStateFlow()

    override suspend fun open(id: ClusterId): Outcome<ClusterSession> = mutex.withLock {
        sessions.value.firstOrNull { it.clusterId == id }?.let { existing ->
            sessions.value = listOf(existing) + sessions.value.filter { it !== existing }
            return@withLock Outcome.Success(existing)
        }
        val cluster = clusters.find(id) ?: return@withLock Outcome.Failure(TalosFailure.UnknownCluster(id))
        if (suspended || vault.state.value != VaultState.Unlocked) return@withLock Outcome.Failure(TalosFailure.VaultLocked)
        cluster.endpoints.firstOrNull { EndpointAddress.parse(it) == null }?.let {
            return@withLock Outcome.Failure(TalosFailure.InvalidEndpoint(it))
        }
        // talos-kmp tries the endpoints in order; any of them may be the one that answers, so every local one needs access.
        for (endpoint in cluster.endpoints) {
            localNetwork(hostOf(endpoint))?.let { return@withLock Outcome.Failure(it) }
        }
        val identity: suspend () -> Outcome<VaultSecret.TalosIdentity> = {
            when (val entry = vault.get(cluster.vaultRef)) {
                is Outcome.Failure -> entry
                is Outcome.Success -> (entry.value as? VaultSecret.TalosIdentity)?.let { Outcome.Success(it) }
                    ?: Outcome.Failure(TalosFailure.Unexpected("the vault entry is not a Talos identity"))
            }
        }
        when (val created = factory.create(cluster, identity)) {
            is Outcome.Failure -> created
            is Outcome.Success -> {
                val session = created.value
                val all = listOf(session) + sessions.value
                all.drop(maxLive).forEach { it.close() }
                sessions.value = all.take(maxLive)
                Outcome.Success(session)
            }
        }
    }

    override suspend fun dispose(id: ClusterId): Unit = mutex.withLock {
        sessions.value.filter { it.clusterId == id }.forEach { it.close() }
        sessions.value = sessions.value.filter { it.clusterId != id }
    }

    override suspend fun renew() {
        mutableRevision.value++
    }

    override suspend fun whileUnlocked(work: suspend CoroutineScope.() -> Unit) = this.work.run(work)

    override suspend fun disposeAll() {
        // Before the mutex: an open() of a screen holds it, and must not hold up the lock.
        work.end()
        mutex.withLock {
            suspended = true
            sessions.value.forEach { it.close() }
            sessions.value = emptyList()
        }
    }

    override suspend fun resume() {
        mutex.withLock { suspended = false }
        work.begin()
        mutableRevision.value++
    }

    companion object {
        const val MAX_LIVE: Int = 3

        /** The host of a talosconfig endpoint: `host`, `host:port`, `[v6]:port` or a bare IPv6 literal. */
        fun hostOf(endpoint: String): String {
            val value = endpoint.trim().removePrefix("https://").trimEnd('/')
            return when {
                value.startsWith("[") -> value.substringAfter('[').substringBefore(']')
                value.count { it == ':' } == 1 -> value.substringBefore(':')
                else -> value
            }
        }
    }
}
