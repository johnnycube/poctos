package io.github.johnnycube.poctos.data.vault

import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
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
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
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

    /** Where the vault key lives, for the settings screen. Null until the key exists. */
    val securityLevel: StateFlow<KeySecurityLevel?> = mutableSecurityLevel.asStateFlow()

    override suspend fun unlock(): Outcome<Unit> = mutex.withLock {
        if (contentKey != null) return@withLock Outcome.Success(Unit)
        try {
            val document = withContext(ioContext) { store.read() }
            val wrapped = document.wrappedKey
            // A key is made only here, and only while the file holds nothing that the old one wrapped.
            val cipher = withContext(ioContext) { if (wrapped == null) vaultKey.createCipher() else vaultKey.decryptCipher(wrapped.iv) }
            mutableSecurityLevel.value = withContext(ioContext) { levelOrNull() }
            val cipherAfterPrompt = when (val result = authenticator.authenticate(unlockPrompt, cipher)) {
                is AuthResult.Authenticated -> result.cipher
                AuthResult.Cancelled -> return@withLock Outcome.Failure(TalosFailure.AuthenticationCancelled)
                AuthResult.NoScreenLock -> return@withLock Outcome.Failure(TalosFailure.NoScreenLock)
                AuthResult.TooManyTries -> return@withLock Outcome.Failure(TalosFailure.TooManyTries)
                AuthResult.Closed -> return@withLock Outcome.Failure(TalosFailure.PromptClosed)
                is AuthResult.Unavailable -> return@withLock Outcome.Failure(TalosFailure.Unexpected(result.reason))
                is AuthResult.Failed -> return@withLock Outcome.Failure(TalosFailure.Unexpected(result.reason))
            }
            // The Keystore refuses here when the prompt did not authenticate this cipher, or when the key was invalidated
            // between init and use. Either way nothing was decrypted.
            val key = if (wrapped == null) {
                val fresh = Aead.newKey(random)
                val sealed = keystoreAnswer {
                    cipherAfterPrompt.updateAAD(VaultAad.contentKey())
                    Sealed(cipherAfterPrompt.iv, cipherAfterPrompt.doFinal(fresh))
                }
                withContext(ioContext) { store.write(VaultDocument(sealed, document.entries)) }
                fresh
            } else {
                keystoreAnswer {
                    cipherAfterPrompt.updateAAD(VaultAad.contentKey())
                    cipherAfterPrompt.doFinal(wrapped.ciphertext)
                }
            }
            contentKey = key
            mutableState.value = VaultState.Unlocked
            Outcome.Success(Unit)
        } catch (e: GeneralSecurityException) {
            Outcome.Failure(keyFailure(e))
        } catch (e: IOException) {
            Outcome.Failure(fileFailure(e))
        }
    }

    /** Only shown, so no answer is no reason to stop an unlock. */
    private fun levelOrNull(): KeySecurityLevel? = try {
        vaultKey.securityLevel()
    } catch (_: GeneralSecurityException) {
        null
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
                val document = store.read()
                store.write(document.with(ref.value, Aead.seal(key, plaintext, VaultAad.entry(ref))))
                Outcome.Success(Unit)
            } catch (e: IOException) {
                Outcome.Failure(fileFailure(e))
            } finally {
                plaintext.fill(0)
            }
        }
    }

    override suspend fun get(ref: VaultRef): Outcome<VaultSecret> = mutex.withLock {
        val key = contentKey ?: return@withLock Outcome.Failure(TalosFailure.VaultLocked)
        withContext(ioContext) {
            val document = try {
                store.read()
            } catch (e: IOException) {
                return@withContext Outcome.Failure(fileFailure(e))
            }
            val sealed = document.entries[ref.value] ?: return@withContext Outcome.Failure(TalosFailure.ClientKeyUnreadable)
            val plaintext = try {
                Aead.open(key, sealed, VaultAad.entry(ref))
            } catch (@Suppress("SwallowedException") e: GeneralSecurityException) {
                // detekt: the entry does not open, and how it failed is for nobody to read.
                return@withContext Outcome.Failure(TalosFailure.ClientKeyUnreadable)
            }
            try {
                Outcome.Success(secret(SecretCodec.decode(plaintext)))
            } catch (@Suppress("SwallowedException") e: IllegalArgumentException) {
                // detekt: the text of the decoder may quote the key.
                Outcome.Failure(TalosFailure.Unexpected("a vault entry cannot be read"))
            } finally {
                plaintext.fill(0)
            }
        }
    }

    override suspend fun delete(ref: VaultRef): Unit = mutex.withLock {
        withContext(ioContext) {
            try {
                val document = store.read()
                if (ref.value in document.entries) store.write(document.without(ref.value))
            } catch (_: IOException) {
                // The entry stays sealed, and the sweep after the next unlock takes it once no cluster names it.
            }
        }
    }

    override suspend fun refs(): Set<VaultRef> = mutex.withLock {
        withContext(ioContext) {
            try {
                store.read().entries.keys.mapTo(mutableSetOf(), ::VaultRef)
            } catch (_: IOException) {
                emptySet()
            }
        }
    }

    /** The file first: without it the key opens nothing, and the next unlock makes a new one in its place. */
    override suspend fun reset(): Unit = mutex.withLock {
        contentKey?.fill(0)
        contentKey = null
        mutableState.value = VaultState.Locked
        withContext(ioContext) {
            store.delete()
            try {
                vaultKey.delete()
            } catch (_: GeneralSecurityException) {
                // It wraps nothing any more.
            }
        }
        mutableSecurityLevel.value = null
    }

    private fun fileFailure(e: IOException): TalosFailure =
        if (e is VaultFileCorruptedException) TalosFailure.VaultDamaged else TalosFailure.VaultFileUnavailable

    private fun stored(secret: VaultSecret): StoredSecret = when (secret) {
        is VaultSecret.TalosIdentity -> StoredSecret.TalosIdentity(secret.certificatePem, secret.privateKeyPem.reveal())
    }

    private fun secret(stored: StoredSecret): VaultSecret = when (stored) {
        is StoredSecret.TalosIdentity -> VaultSecret.TalosIdentity(stored.certificatePem, SecretValue(stored.privateKeyPem))
    }

    private fun keyFailure(e: GeneralSecurityException): TalosFailure = when (e) {
        is WrappingKeyInvalidatedException -> TalosFailure.VaultKeyInvalidated
        // The wrapped key was sealed by another key, or changed since.
        is AEADBadTagException -> TalosFailure.VaultDamaged
        is NoScreenLockException -> TalosFailure.NoScreenLock
        is InsecureKeystoreException -> TalosFailure.Unexpected("this device has no hardware-backed keystore")
        else -> TalosFailure.KeystoreUnavailable
    }
}
