package io.github.johnnycube.poctos.data.vault

import android.content.Context
import android.content.pm.ApplicationInfo
import java.security.GeneralSecurityException
import javax.crypto.Cipher

/**
 * Where a Keystore key lives. There is no software level on purpose: a key that the platform reports as software
 * backed is deleted and refused (owner decision in docs/decisions/0001: StrongBox first, then TEE, never software).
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
 * Whether software-backed keys are accepted (security review, Vault 1: never). Devices that launched with Android 8 or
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
 */
interface WrappingKey {
    /** A cipher in encrypt mode with an IV the cipher chose. Creates the key on first use. */
    fun encryptCipher(): Cipher

    /** A cipher in decrypt mode. Throws [WrappingKeyInvalidatedException] when the key was invalidated or is missing. */
    fun decryptCipher(iv: ByteArray): Cipher

    /** Null while no key exists. */
    fun securityLevel(): KeySecurityLevel?

    fun delete()
}

/**
 * The key can never be used again: the screen lock was removed, the key is gone, or, rarely, the platform lost it.
 * Enrolling biometrics or changing the PIN does not cause it (see [KeystoreWrappingKey]). Whatever the key wrapped is
 * lost; the vault reports `VaultKeyInvalidated` and offers a reset.
 */
class WrappingKeyInvalidatedException(message: String, cause: Throwable? = null) : GeneralSecurityException(message, cause)

/** The device offers only software-backed keys, which the vault refuses unless [SoftwareKeyPolicy] allows them. */
class InsecureKeystoreException(message: String) : GeneralSecurityException(message)

/** A key that needs user authentication cannot exist without a secure screen lock. */
class NoScreenLockException(message: String, cause: Throwable? = null) : GeneralSecurityException(message, cause)
