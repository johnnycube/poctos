package io.github.johnnycube.poctos.domain.testing

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.DatabaseState
import io.github.johnnycube.poctos.domain.model.ListSort
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SortedList
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.port.CertificateDates
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.port.IdGenerator
import io.github.johnnycube.poctos.domain.port.ListSortStore
import io.github.johnnycube.poctos.domain.port.LocalDatabase
import io.github.johnnycube.poctos.domain.port.TalosconfigReader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlin.time.Instant

class FakeClusterRepository(initial: List<TalosCluster> = emptyList()) : ClusterRepository {
    private val clusters = MutableStateFlow(initial.associateBy { it.id })

    val all: List<TalosCluster> get() = clusters.value.values.sortedBy { it.name }

    override fun observeAll(): Flow<List<TalosCluster>> = clusters.map { map -> map.values.sortedBy { it.name } }

    override suspend fun find(id: ClusterId): TalosCluster? = clusters.value[id]

    override suspend fun save(cluster: TalosCluster) {
        clusters.value = clusters.value + (cluster.id to cluster)
    }

    override suspend fun remove(id: ClusterId) {
        clusters.value = clusters.value - id
    }
}

class FakeCredentialVault(unlocked: Boolean = true) : CredentialVault {
    private val mutableState = MutableStateFlow<VaultState>(if (unlocked) VaultState.Unlocked else VaultState.Locked)
    override val state: StateFlow<VaultState> = mutableState.asStateFlow()

    val entries: MutableMap<VaultRef, VaultSecret> = mutableMapOf()
    val deleted: MutableList<VaultRef> = mutableListOf()
    var unlockResult: Outcome<Unit> = Outcome.Success(Unit)
    var lockCount: Int = 0
        private set
    var reads: Int = 0
        private set

    /** Refs whose put fails, to test that nothing is half imported. */
    val failingPuts: MutableSet<VaultRef> = mutableSetOf()

    override suspend fun unlock(): Outcome<Unit> {
        if (unlockResult is Outcome.Success) mutableState.value = VaultState.Unlocked
        return unlockResult
    }

    override suspend fun lock() {
        lockCount++
        mutableState.value = VaultState.Locked
    }

    override suspend fun put(ref: VaultRef, secret: VaultSecret): Outcome<Unit> {
        if (mutableState.value == VaultState.Locked) return Outcome.Failure(TalosFailure.VaultLocked)
        if (ref in failingPuts) return Outcome.Failure(TalosFailure.Unexpected("put failed"))
        entries[ref] = secret
        return Outcome.Success(Unit)
    }

    override suspend fun get(ref: VaultRef): Outcome<VaultSecret> {
        if (mutableState.value == VaultState.Locked) return Outcome.Failure(TalosFailure.VaultLocked)
        reads++
        return entries[ref]?.let { Outcome.Success(it) } ?: Outcome.Failure(TalosFailure.Unexpected("no vault entry"))
    }

    override suspend fun delete(ref: VaultRef) {
        deleted += ref
        entries.remove(ref)
    }

    override suspend fun refs(): Set<VaultRef> = entries.keys.toSet()

    /** Makes [reset] throw, as a file that cannot be deleted does. */
    var failingReset: Boolean = false
    var resets: Int = 0
        private set

    override suspend fun reset() {
        check(!failingReset) { "vault not deleted" }
        resets++
        entries.clear()
        unlockResult = Outcome.Success(Unit)
        mutableState.value = VaultState.Locked
    }
}

/** The database as a step: open at once, or what [outcomes] says for each call of [open], in order. */
class FakeLocalDatabase(vararg outcomes: DatabaseState, listLost: Boolean = false) : LocalDatabase {
    private val scripted = ArrayDeque(outcomes.toList())
    private val mutableState = MutableStateFlow<DatabaseState>(DatabaseState.Closed)
    private val mutableListLost = MutableStateFlow(listLost)
    private var generation = 0
    override val state: StateFlow<DatabaseState> = mutableState.asStateFlow()
    override val listLost: StateFlow<Boolean> = mutableListLost.asStateFlow()
    var opens: Int = 0
        private set
    var deletes: Int = 0
        private set

    /** Makes [delete] throw, as a file that cannot be deleted does. */
    var failingDelete: Boolean = false

    override suspend fun open() {
        if (mutableState.value is DatabaseState.Open) return
        opens++
        mutableState.value = scripted.removeFirstOrNull() ?: DatabaseState.Open(++generation)
    }

    override suspend fun acknowledgeLoss() {
        mutableListLost.value = false
    }

    override suspend fun delete() {
        check(!failingDelete) { "database not deleted" }
        deletes++
        scripted.clear()
        mutableState.value = DatabaseState.Deleted
    }
}

class FakeTalosconfigReader(
    var result: Outcome<TalosconfigPreview> = Outcome.Failure(TalosFailure.InvalidTalosconfig("not scripted")),
) : TalosconfigReader {
    val reads: MutableList<TalosconfigText> = mutableListOf()

    override suspend fun read(source: TalosconfigText): Outcome<TalosconfigPreview> {
        reads += source
        return result
    }
}

/** `id-1`, `id-2`, ... */
class SequentialIds(private val prefix: String = "id-") : IdGenerator {
    private var next = 1

    override fun newId(): String = prefix + next++
}

/** The CA dates by PEM text; a text not in [byPem] has none, as a PEM that is not a certificate. */
class FakeCertificateDates(var byPem: Map<String, Instant> = emptyMap()) : CertificateDates {
    override suspend fun notAfter(pem: String): Instant? = byPem[pem]
}

/** The stored sort orders, in memory. [failing] makes every call throw, as a database that cannot be opened would. */
class FakeListSortStore(initial: Map<Pair<ClusterId, SortedList>, ListSort> = emptyMap()) : ListSortStore {
    val stored: MutableMap<Pair<ClusterId, SortedList>, ListSort> = initial.toMutableMap()
    var failing: Boolean = false
    var saves: Int = 0
        private set
    private var held: CompletableDeferred<Unit>? = null

    /** Lets [find] wait until [release], as a slow database read does, so a choice can come before the stored sort. */
    fun hold() {
        if (held == null) held = CompletableDeferred()
    }

    fun release() {
        held?.complete(Unit)
        held = null
    }

    override suspend fun find(cluster: ClusterId, list: SortedList): ListSort? {
        held?.await()
        check(!failing) { "store unavailable" }
        return stored[cluster to list]
    }

    override suspend fun save(cluster: ClusterId, list: SortedList, sort: ListSort) {
        check(!failing) { "store unavailable" }
        saves++
        stored[cluster to list] = sort
    }
}
