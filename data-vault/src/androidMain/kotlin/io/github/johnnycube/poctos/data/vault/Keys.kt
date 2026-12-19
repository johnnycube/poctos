package io.github.johnnycube.poctos.data.vault

import android.content.Context
import android.content.pm.ApplicationInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import java.io.IOException
import java.security.GeneralSecurityException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher

/**
 * Where a Keystore key lives. There is no software level on purpose: a key that the platform reports as software
 * backed is deleted and refused (StrongBox first, then TEE, never software).
 */
enum class KeySecurityLevel {
    /** A separate secure element (Android's StrongBox). */
    STRONGBOX,

    /** The trusted execution environment of the main processor. */
    TRUSTED_ENVIRONMENT,

    /** Secure hardware the platform cannot name further, for example API 30, which only reports "inside secure hardware". */
    UNKNOWN_SECURE,

    /**
     * Keys in the Keystore daemon's memory, as on the emulator. Refused unless [SoftwareKeyPolicy] allows them, which
     * only a debuggable build can; shown to the user whenever it is in use.
     */
    SOFTWARE,
}

/**
 * Whether software-backed keys are accepted: never on a user's device. Devices that launched with Android 8 or
 * later must have a hardware keystore, so the emulator is the place where this matters: without the allowance a debug
 * build could not unlock there, and the instrumented tests could not run. [allowWhenDebuggable] checks the installed
 * app's own debuggable flag rather than trusting the caller, so a release build refuses whatever the wiring says.
 */
class SoftwareKeyPolicy private constructor(val allowed: Boolean) {
    companion object {
        val REFUSE: SoftwareKeyPolicy = SoftwareKeyPolicy(allowed = false)

        fun allowWhenDebuggable(context: Context): SoftwareKeyPolicy =
            SoftwareKeyPolicy(allowed = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
    }
}

/**
 * A symmetric AES-256-GCM key that wraps other keys: the vault's content key and the database key.
 *
 * An interface so the vault's logic runs on the JVM with a software key in tests; on a device it is always
 * [KeystoreWrappingKey]. Ciphers come out initialised; for a key that needs user authentication per use, the caller must
 * pass the cipher through a BiometricPrompt `CryptoObject` before the first `updateAAD` or `doFinal`.
 *
 * Every call fails in one of two ways. [WrappingKeyInvalidatedException] says that the key is lost for certain, and only
 * that allows its owner to give up what it wrapped. [StorageUnavailableException] says that nothing is known: delete
 * nothing, ask again.
 */
interface WrappingKey {
    /**
     * A cipher in encrypt mode of a new key, which replaces the one there is, if any. Only for an owner that holds nothing
     * wrapped by this key: what the old one wrapped can never be opened again.
     */
    fun createCipher(): Cipher

    /** A cipher in encrypt mode of the key there is. Never creates one. */
    fun encryptCipher(): Cipher

    /** A cipher in decrypt mode of the key there is. */
    fun decryptCipher(iv: ByteArray): Cipher

    /** Null while no key exists. */
    fun securityLevel(): KeySecurityLevel?

    fun delete()
}

/**
 * The key can never be used again: the screen lock was removed, the key is gone, or, rarely, the platform lost it.
 * Enrolling biometrics or changing the PIN does not cause it (see [KeystoreWrappingKey]). Whatever the key wrapped is
 * lost; the vault reports `VaultKeyInvalidated`, and the lock screen offers a reset.
 */
class WrappingKeyInvalidatedException(message: String, cause: Throwable? = null) : GeneralSecurityException(message, cause)

/** The device offers only software-backed keys, which the vault refuses unless [SoftwareKeyPolicy] allows them. */
class InsecureKeystoreException(message: String) : GeneralSecurityException(message)

/** A key that needs user authentication cannot exist without a secure screen lock. */
class NoScreenLockException(message: String, cause: Throwable? = null) : GeneralSecurityException(message, cause)

/**
 * The Keystore or a file gave no answer: a service that is down or busy, a locked device, an error while reading or writing.
 * It says nothing about the key or the file, so nothing is deleted or replaced for it, and the same call can be tried again.
 */
open class StorageUnavailableException(message: String, cause: Throwable? = null) : GeneralSecurityException(message, cause)

/**
 * Android says that the key cannot be recovered and gives no error of its service as the reason, but not in the words of its
 * own invalidation. No proof of a loss, so nothing is deleted for it. But the next try will most likely end the same, as on a
 * phone that words the invalidation in another way, so the user must be offered a way out.
 */
class KeyUnreadableException(cause: Throwable) : StorageUnavailableException("the key cannot be read", cause)

/**
 * Runs one use of a Keystore key and sorts what it throws. Two answers are certain and pass: the platform's own permanent
 * invalidation, and a tag that does not fit ([AEADBadTagException]), which says the text was sealed by another key or
 * changed since. Everything else is [StorageUnavailableException], the runtime exceptions included that Android throws when
 * its service is gone (`ProviderException`, `IllegalStateException`).
 */
internal fun <T> keystoreAnswer(block: () -> T): T = try {
    block()
} catch (e: Exception) {
    throw when (e) {
        is WrappingKeyInvalidatedException, is InsecureKeystoreException, is NoScreenLockException -> e
        is StorageUnavailableException, is AEADBadTagException -> e
        is KeyPermanentlyInvalidatedException -> WrappingKeyInvalidatedException("the key was invalidated", e)
        is GeneralSecurityException, is IOException, is RuntimeException -> StorageUnavailableException("the keystore did not answer", e)
        else -> e
    }
}
