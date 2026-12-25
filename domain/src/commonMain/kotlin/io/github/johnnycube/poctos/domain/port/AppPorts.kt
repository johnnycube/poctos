package io.github.johnnycube.poctos.domain.port

import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.AppSettings
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.DatabaseState
import io.github.johnnycube.poctos.domain.model.ListSort
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.model.SameMachine
import io.github.johnnycube.poctos.domain.model.SortedList
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.VaultState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Instant

// App-scoped outbound ports. One instance each in AppGraph. Adapters implement them; tests use the hand-written fakes of
// `domain-testing`, never mocks. No port here writes to a cluster: the writes are the session's `MachineWrites`.

/** Stored clusters. Database only: it never touches the vault or sessions; `RemoveCluster` coordinates those. */
interface ClusterRepository {
    /** By name. Emits on every change. */
    fun observeAll(): Flow<List<TalosCluster>>

    suspend fun find(id: ClusterId): TalosCluster?

    /** Insert or update in place. */
    suspend fun save(cluster: TalosCluster)

    suspend fun remove(id: ClusterId)
}

/**
 * The only place credentials are stored. Values are encrypted with a key that needs user authentication; decrypted
 * values live in cluster sessions only, which the lock closes first.
 */
interface CredentialVault {
    val state: StateFlow<VaultState>

    /**
     * Shows the biometric or device credential prompt. Fails with `AuthenticationCancelled`, `TooManyTries`,
     * `PromptClosed` or `NoScreenLock`, with `VaultKeyInvalidated` or `VaultDamaged` when what is stored is lost, and with
     * `KeystoreUnavailable`, `VaultFileUnavailable` or `Unexpected` when it may work the next time. `SoftwareKeysOnly` is a
     * device the app cannot run on. It deletes nothing, whatever fails.
     */
    suspend fun unlock(): Outcome<Unit>

    /** Wipes decrypted material from memory. Idempotent. */
    suspend fun lock()

    /** Fails with `VaultLocked` while locked. Replaces an existing entry. */
    suspend fun put(ref: VaultRef, secret: VaultSecret): Outcome<Unit>

    /**
     * Fails with `VaultLocked` while locked, with `ClientKeyUnreadable` for a ref without an entry or an entry that does not
     * decrypt, and with `VaultFileUnavailable` when the file gave no answer now, which says nothing about the entry.
     */
    suspend fun get(ref: VaultRef): Outcome<VaultSecret>

    /**
     * Works while locked: deleting needs no key. Idempotent. Says nothing when the file cannot be written now: the entry
     * stays sealed, and `ClusterStore.removeLeftBehind` takes it after the next unlock.
     */
    suspend fun delete(ref: VaultRef)

    /** The entries there are, by name; nothing is decrypted, so it works while locked. Empty when the file cannot be read. */
    suspend fun refs(): Set<VaultRef>

    /** Deletes every entry and the key, and leaves the vault locked and empty. Throws when the file stays. Idempotent. */
    suspend fun reset()
}

/**
 * The encrypted database as a whole. It opens as a step of its own, after the unlock and before any screen reads from it,
 * because it can fail: the key may not be at hand, the file damaged, or its conversion to this version go wrong.
 */
interface LocalDatabase {
    val state: StateFlow<DatabaseState>

    /** The cluster list was lost with its key, and the user was not told yet. It survives the end of the process. */
    val listLost: StateFlow<Boolean>

    /** Opens it unless it is open. Never throws: [state] has the outcome. Not cancelled halfway. */
    suspend fun open()

    /** The user knows that the list was lost. */
    suspend fun acknowledgeLoss()

    /** Deletes the database and its key, open or not. Throws when one of them stays. Idempotent. */
    suspend fun delete()
}

/**
 * Reads a talosconfig into a preview: contexts, endpoints, CA fingerprint, the roles of the client certificate and what
 * stands in the way of importing each context. Never opens a network connection and never keeps the text. YAML and
 * X.509 live in the gateway (`data-talos`), not in the domain.
 */
fun interface TalosconfigReader {
    /** Fails with `InvalidTalosconfig` when the text is not a talosconfig at all. */
    suspend fun read(source: TalosconfigText): Outcome<TalosconfigPreview>
}

/**
 * Reads when a certificate in PEM ends. X.509 lives in the gateway (`data-talos`), not in the domain. A text that is not
 * a certificate has no date: null, never a failure, since the date only decides whether to warn. Suspending: parsing
 * X.509 is no work for the main thread, so the adapter does it on a dispatcher of its own.
 */
interface CertificateDates {
    suspend fun notAfter(pem: String): Instant?
}

/** Random identifiers for clusters. A port so tests get stable ids. */
fun interface IdGenerator {
    fun newId(): String
}

/**
 * The action log of the writes (spec, "The action log"): append-only, never uploaded. A sent write has a started row and
 * an outcome row under one attempt id.
 */
interface ActionLog {
    suspend fun append(entry: ActionLogEntry)

    /**
     * The rows of every attempt on [machine] that was sent, the ones with a started row, through any registration of its
     * cluster, oldest first. A confirmed write that was not sent left the machine alone, so it is not here. `LastWrite` reads
     * them. Emits on change.
     */
    fun observeSent(machine: SameMachine): Flow<List<ActionLogEntry>>

    /**
     * The rows of every attempt on [machine] that was sent or answered later than [since], oldest first, each attempt with
     * all its rows: an answer can come long after the start, when the phone slept. A later attempt never hides an earlier one
     * here (an accepted reboot followed by a refused one still takes the machine away).
     */
    suspend fun sentSince(machine: SameMachine, since: Instant): List<ActionLogEntry>
}

/**
 * The order the user chose for a list, per cluster, kept across restarts in the encrypted database. It holds the
 * cluster's id, the list and the column's name, nothing of the cluster's machines; removing the cluster removes it.
 */
interface ListSortStore {
    /** Null when nothing is stored, also for a cluster that is not stored, and for a row this build cannot read. */
    suspend fun find(cluster: ClusterId, list: SortedList): ListSort?

    /** Replaces the stored order. A cluster that is not stored (removed meanwhile) keeps nothing. */
    suspend fun save(cluster: ClusterId, list: SortedList, sort: ListSort)
}

/**
 * The app's own settings on this device: the size of rows and keys. Stored outside the vault and the database, since the app
 * is drawn with them from its first frame. [settings] holds the stored values from construction, so none waits for storage.
 *
 * A setter stores first and changes [settings] only once the value is stored, so the app never runs on a value that
 * the next process would not see. A value that cannot be stored fails with `Unexpected` and changes nothing.
 */
interface AppSettingsStore {
    val settings: StateFlow<AppSettings>

    suspend fun setRowSize(size: RowSize): Outcome<Unit>
}
