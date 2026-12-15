package io.github.johnnycube.poctos.data.vault

import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.port.CredentialVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.SecureRandom
import kotlin.coroutines.CoroutineContext

/**
 * The [CredentialVault] of Android, the same vault as pock8s's.
 *
 * Two keys:
 * - the vault key, AES-256-GCM in the AndroidKeyStore ([KeystoreWrappingKey]): StrongBox or TEE, never software,
 *   `setUnlockedDeviceRequired`, invalidated when the screen lock is removed (not by biometric enrolment), and usable
 *   only for one operation after a strong biometric or device credential prompt
 *   (`AUTH_BIOMETRIC_STRONG | AUTH_DEVICE_CREDENTIAL`, timeout 0);
 * - a random 256-bit content key, stored only wrapped by the vault key, held in memory while unlocked.
 *
 * [unlock] passes the vault key's cipher through BiometricPrompt as a `CryptoObject` and unwraps the content key with
 * it, so "unlocked" means the Keystore itself saw the authentication: an authenticator that only claims success gets a
 * cipher the Keystore refuses. Per-use authentication on the vault key with one wrapped content key is what lets one
 * prompt unlock many entries: GCM allows one operation per cipher, and a prompt per credential would make every
 * reconnect ask the user.
 *
 * Every entry is sealed with the content key and associated data binding format version, owner and entry name
 * ([VaultAad]). [lock] overwrites the content key; nothing decrypted is cached here, so after a lock no entry can be
 * read without a new prompt. Decrypted values handed out live in the cluster sessions, which `LockApp` closes first.
 *
 * The Talos client key is stored as PEM text inside its sealed entry, not as a Keystore key: Talos up to 1.14 issues Ed25519
 * client keys, which the Keystore of minSdk 30 cannot hold and talos-kmp's TLS cannot use from the Keystore anyway
 * (docs/decisions/0001-talos-client-key-storage.md). It is as safe at rest as every other entry; [get] hands it out
 * only while unlocked, to the session factory, which keeps it in the live client until the session closes.
 */
class KeystoreCredentialVault internal constructor(
    private val store: VaultFileStore,
    private val vaultKey: WrappingKey,
    private val authenticator: UserAuthenticator,
    private val unlockPrompt: AuthPrompt,
    private val ioContext: CoroutineContext,
    private val random: SecureRandom,
) : CredentialVault {
    constructor(
        file: File,
        vaultKey: WrappingKey,
        authenticator: UserAuthenticator,
        unlockPrompt: AuthPrompt,
        ioContext: CoroutineContext,
    ) : this(VaultFileStore(file), vaultKey, authenticator, unlockPrompt, ioContext, SecureRandom())

    private val mutex = Mutex()
    private val mutableState = MutableStateFlow<VaultState>(VaultState.Locked)
    private val mutableSecurityLevel = MutableStateFlow<KeySecurityLevel?>(null)

    /** Wiped by [lock]. Only touched under [mutex]. */
    private var contentKey: ByteArray? = null

    override val state: StateFlow<VaultState> = mutableState.asStateFlow()

    /** Where the vault key lives, for the settings screen (security review, Vault 1). Null until the key exists. */
    val securityLevel: StateFlow<KeySecurityLevel?> = mutableSecurityLevel.asStateFlow()

    override suspend fun unlock(): Outcome<Unit> = mutex.withLock {
        if (contentKey != null) return@withLock Outcome.Success(Unit)
        val document = withContext(ioContext) { readDocument() } ?: return@withLock corrupted()
        val wrapped = document.wrappedKey
        val cipher = try {
            withContext(ioContext) { if (wrapped == null) vaultKey.encryptCipher() else vaultKey.decryptCipher(wrapped.iv) }
        } catch (e: GeneralSecurityException) {
            return@withLock Outcome.Failure(keyFailure(e))
        }
        mutableSecurityLevel.value = vaultKey.securityLevel()
        val cipherAfterPrompt = when (val result = authenticator.authenticate(unlockPrompt, cipher)) {
            is AuthResult.Authenticated -> result.cipher
            AuthResult.Cancelled -> return@withLock Outcome.Failure(TalosFailure.AuthenticationCancelled)
            is AuthResult.Unavailable -> return@withLock Outcome.Failure(TalosFailure.Unexpected(result.reason))
            is AuthResult.Failed -> return@withLock Outcome.Failure(TalosFailure.Unexpected(result.reason))
        }
        try {
            cipherAfterPrompt.updateAAD(VaultAad.contentKey())
            val key = if (wrapped == null) {
                val fresh = Aead.newKey(random)
                val sealed = Sealed(cipherAfterPrompt.iv, cipherAfterPrompt.doFinal(fresh))
                withContext(ioContext) { store.write(VaultDocument(sealed, document.entries)) }
                fresh
            } else {
                cipherAfterPrompt.doFinal(wrapped.ciphertext)
            }
            check(key.size == Aead.KEY_BYTES) { "content key of the wrong size" }
            contentKey = key
            mutableState.value = VaultState.Unlocked
            Outcome.Success(Unit)
        } catch (e: GeneralSecurityException) {
            // The Keystore refused the operation: the prompt did not authenticate this cipher, or the key was invalidated
            // between init and use. Either way nothing was decrypted.
            Outcome.Failure(keyFailure(e))
        } catch (e: ProviderException) {
            Outcome.Failure(keyFailure(e))
        } catch (e: IOException) {
            Outcome.Failure(TalosFailure.Unexpected("the vault file cannot be written"))
        }
    }

    override suspend fun lock(): Unit = mutex.withLock {
        contentKey?.fill(0)
        contentKey = null
        mutableState.value = VaultState.Locked
    }

    override suspend fun put(ref: VaultRef, secret: VaultSecret): Outcome<Unit> = mutex.withLock {
        val key = contentKey ?: return@withLock Outcome.Failure(TalosFailure.VaultLocked)
        withContext(ioContext) {
            val plaintext = SecretCodec.encode(stored(secret))
            try {
                val document = readDocument() ?: return@withContext corrupted()
                store.write(document.with(ref.value, Aead.seal(key, plaintext, VaultAad.entry(ref))))
                Outcome.Success(Unit)
            } catch (e: IOException) {
                Outcome.Failure(TalosFailure.Unexpected("the vault file cannot be written"))
            } finally {
                plaintext.fill(0)
            }
        }
    }

    override suspend fun get(ref: VaultRef): Outcome<VaultSecret> = mutex.withLock {
        val key = contentKey ?: return@withLock Outcome.Failure(TalosFailure.VaultLocked)
        withContext(ioContext) {
            val document = readDocument() ?: return@withContext corrupted()
            val sealed = document.entries[ref.value] ?: return@withContext Outcome.Failure(TalosFailure.NotFound("no vault entry"))
            val plaintext = try {
                Aead.open(key, sealed, VaultAad.entry(ref))
            } catch (e: GeneralSecurityException) {
                return@withContext Outcome.Failure(TalosFailure.Unexpected("a vault entry failed authentication"))
            }
            try {
                Outcome.Success(secret(SecretCodec.decode(plaintext)))
            } catch (e: IllegalArgumentException) {
                Outcome.Failure(TalosFailure.Unexpected("a vault entry cannot be read"))
            } finally {
                plaintext.fill(0)
            }
        }
    }

    override suspend fun delete(ref: VaultRef): Unit = mutex.withLock {
        withContext(ioContext) {
            val document = readDocument()
            if (document != null && ref.value in document.entries) store.write(document.without(ref.value))
        }
    }

    override suspend fun refs(): Set<VaultRef> = mutex.withLock {
        withContext(ioContext) { readDocument()?.entries?.keys.orEmpty().mapTo(mutableSetOf(), ::VaultRef) }
    }

    /**
     * Starts over after `VaultKeyInvalidated`: deletes the vault key and the file. Stored credentials are lost, which is
     * the point of invalidation; clusters stay and need their talosconfig imported again.
     */
    suspend fun reset(): Unit = mutex.withLock {
        contentKey?.fill(0)
        contentKey = null
        mutableState.value = VaultState.Locked
        withContext(ioContext) {
            store.delete()
            vaultKey.delete()
        }
        mutableSecurityLevel.value = null
    }

    private fun readDocument(): VaultDocument? = try {
        store.read()
    } catch (_: VaultFileCorruptedException) {
        null
    }

    private fun <T> corrupted(): Outcome<T> = Outcome.Failure(TalosFailure.Unexpected("the vault file is damaged; reset the vault"))

    private fun stored(secret: VaultSecret): StoredSecret = when (secret) {
        is VaultSecret.TalosIdentity -> StoredSecret.TalosIdentity(secret.certificatePem, secret.privateKeyPem.reveal())
    }

    private fun secret(stored: StoredSecret): VaultSecret = when (stored) {
        is StoredSecret.TalosIdentity -> VaultSecret.TalosIdentity(stored.certificatePem, SecretValue(stored.privateKeyPem))
    }

    private fun keyFailure(e: Exception): TalosFailure = when (e) {
        is WrappingKeyInvalidatedException -> TalosFailure.VaultKeyInvalidated
        is NoScreenLockException -> TalosFailure.Unexpected("set a screen lock to use the vault")
        is InsecureKeystoreException -> TalosFailure.Unexpected("this device has no hardware-backed keystore")
        else -> TalosFailure.Unexpected("the keystore refused the vault key")
    }
}
