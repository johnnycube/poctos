package io.github.johnnycube.poctos.data.vault

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.Key
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/** One alias of the AndroidKeyStore as the platform gives it, with the platform's exceptions. A test plays its errors. */
internal interface KeystoreEntry {
    val strongBoxAvailable: Boolean

    fun load(): SecretKey?

    /** Replaces the key there is. */
    fun generate(strongBox: Boolean): SecretKey

    fun cipher(mode: Int, key: SecretKey, spec: GCMParameterSpec?): Cipher

    fun levelOf(key: SecretKey): KeySecurityLevel?

    fun delete()

    /** Whether the device has a PIN, pattern or password. */
    fun deviceIsSecure(): Boolean
}

private class AndroidKeystoreEntry(
    private val context: Context,
    private val alias: String,
    private val userAuthentication: Boolean,
) : KeystoreEntry {
    override val strongBoxAvailable = context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)

    private fun keyStore(): KeyStore = KeyStore.getInstance(KeystoreWrappingKey.ANDROID_KEYSTORE).apply { load(null) }

    override fun load(): SecretKey? = keyStore().getKey(alias, null) as? SecretKey

    override fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(KEY_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUnlockedDeviceRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .apply {
                if (userAuthentication) {
                    setUserAuthenticationRequired(true)
                    setUserAuthenticationParameters(0, KeystoreWrappingKey.AUTHENTICATORS)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KeystoreWrappingKey.ANDROID_KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    override fun cipher(mode: Int, key: SecretKey, spec: GCMParameterSpec?): Cipher =
        Cipher.getInstance(TRANSFORMATION).apply { if (spec == null) init(mode, key) else init(mode, key, spec) }

    override fun levelOf(key: SecretKey): KeySecurityLevel? = KeystoreWrappingKey.levelOf(key)

    override fun delete() = keyStore().deleteEntry(alias)

    override fun deviceIsSecure(): Boolean {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        return keyguard.isDeviceSecure
    }

    private companion object {
        const val KEY_BITS = 256
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/**
 * An AES-256-GCM key in the AndroidKeyStore. The one place that decides whether a key is lost for good or whether Android
 * only gave no answer ([WrappingKey]).
 *
 * - StrongBox when the device has one, else the TEE. A key the platform reports as software backed is deleted and
 *   [InsecureKeystoreException] thrown: the vault never falls back silently. Only a
 *   debuggable build may pass a [softwareKeys] policy that keeps it, for the emulator.
 * - `setUnlockedDeviceRequired(true)` for both keys: nothing decrypts while the device is locked, even with the app
 *   process alive.
 * - [userAuthentication] true (the vault key): the key works for one operation after a strong biometric or device
 *   credential prompt (`AUTH_BIOMETRIC_STRONG | AUTH_DEVICE_CREDENTIAL`, timeout 0, API 30+). Because it also accepts
 *   the device credential, the platform binds it to the secure user id of the screen lock alone, not to the enrolled
 *   biometrics (`KeyStore2ParameterUtils.addSids` on API 31 to 37, `KeymasterUtils.addSids` on API 30, the same
 *   rule): enrolling or removing a fingerprint or face and changing the PIN, pattern or password keep it; removing the
 *   screen lock invalidates it, which [decryptCipher] reports as [WrappingKeyInvalidatedException].
 *   `setInvalidatedByBiometricEnrollment` has no effect on such a key, so it is not called and the builder's default
 *   (true) stays, unused. A key for biometrics alone, which a new enrolment would invalidate, is not
 *   used: it loses the device credential as the way back in and destroys the vault with every enrolment. Nothing tells
 *   the user yet that a new finger was enrolled.
 * - [userAuthentication] false (the database key): no per-use authentication; the database holds no
 *   credentials and must open behind the lock screen.
 */
class KeystoreWrappingKey internal constructor(
    private val entry: KeystoreEntry,
    private val userAuthentication: Boolean,
    private val softwareKeys: SoftwareKeyPolicy,
    private val missingMayBeNoAnswer: Boolean,
    private val pause: () -> Unit,
) : WrappingKey {
    constructor(
        context: Context,
        alias: String,
        userAuthentication: Boolean,
        softwareKeys: SoftwareKeyPolicy = SoftwareKeyPolicy.REFUSE,
    ) : this(
        AndroidKeystoreEntry(context, alias, userAuthentication),
        userAuthentication,
        softwareKeys,
        // On API 30 `KeyStore.contains` answers false when its service is gone. Since API 31 null means "no such key".
        missingMayBeNoAnswer = Build.VERSION.SDK_INT < Build.VERSION_CODES.S,
        pause = { SystemClock.sleep(PAUSE_MILLIS) },
    )

    @Synchronized
    override fun createCipher(): Cipher = keystoreAnswer {
        val key = generate()
        // Read now: a key whose place is not known is not used, and the next call makes another one.
        val level = entry.levelOf(key)
        if (!isAcceptable(level, softwareKeys)) {
            entry.delete()
            throw if (level == KeySecurityLevel.SOFTWARE) {
                InsecureKeystoreException("the keystore offers only software keys")
            } else {
                StorageUnavailableException("the keystore did not say where the key is")
            }
        }
        entry.cipher(Cipher.ENCRYPT_MODE, key, null)
    }

    @Synchronized
    override fun encryptCipher(): Cipher = keystoreAnswer { entry.cipher(Cipher.ENCRYPT_MODE, existingKey(), null) }

    @Synchronized
    override fun decryptCipher(iv: ByteArray): Cipher = keystoreAnswer {
        entry.cipher(Cipher.DECRYPT_MODE, existingKey(), GCMParameterSpec(Aead.TAG_BITS, iv))
    }

    @Synchronized
    override fun securityLevel(): KeySecurityLevel? = keystoreAnswer { load()?.let(entry::levelOf) }

    @Synchronized
    override fun delete(): Unit = keystoreAnswer { entry.delete() }

    private fun existingKey(): SecretKey {
        load()?.let { return it }
        if (missingMayBeNoAnswer) {
            pause()
            load()?.let { return it }
        }
        throw WrappingKeyInvalidatedException("the key does not exist")
    }

    /**
     * Android throws the same type for an invalidated key and for an error of its service. The error carries the service's
     * exception as its cause. The invalidation has none, only the message of the exception it replaces
     * (`AndroidKeyStoreSpi.engineGetKey`; read in API 30, 36 and 37, the same in each). An answer that Android cannot make a
     * key of ("Key algorithm unknown") has no cause either and proves nothing, so any other message is no loss, but
     * [KeyUnreadableException].
     */
    private fun load(): SecretKey? = try {
        entry.load()
    } catch (e: UnrecoverableKeyException) {
        throw when {
            e.cause != null -> e
            e.message == INVALIDATED -> WrappingKeyInvalidatedException("the key was invalidated", e)
            else -> KeyUnreadableException(e)
        }
    }

    private fun generate(): SecretKey = try {
        if (entry.strongBoxAvailable) generateInStrongBox() else entry.generate(strongBox = false)
    } catch (e: Exception) {
        // Android says this in several ways, and throws the same types when its service is down. The device knows.
        if (userAuthentication && !entry.deviceIsSecure()) {
            throw NoScreenLockException("a key with user authentication needs a screen lock", e)
        }
        throw e
    }

    /** Some StrongBoxes name themselves and then fail: one more try, then the TEE, or the app could never be used there. */
    private fun generateInStrongBox(): SecretKey {
        repeat(STRONGBOX_TRIES) {
            try {
                return entry.generate(strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                return entry.generate(strongBox = false)
            } catch (_: ProviderException) {
                // Once more, or on to the TEE.
            }
        }
        return entry.generate(strongBox = false)
    }

    companion object {
        const val ANDROID_KEYSTORE: String = "AndroidKeyStore"
        const val VAULT_ALIAS: String = "poctos.vault.v1"
        const val DATABASE_ALIAS: String = "poctos.database.v1"

        /** Strong biometrics or the device PIN, pattern or password; weak (class 2) biometrics never count. */
        const val AUTHENTICATORS: Int = KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL

        private const val INVALIDATED = "User changed or deleted their auth credentials"
        private const val STRONGBOX_TRIES = 2
        private const val PAUSE_MILLIS = 500L

        /** The security level of any AndroidKeyStore key, or null for a level this code does not know. */
        fun levelOf(key: Key): KeySecurityLevel? {
            val info = infoOf(key)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                return when (info.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> KeySecurityLevel.STRONGBOX
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> KeySecurityLevel.TRUSTED_ENVIRONMENT
                    KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE -> KeySecurityLevel.UNKNOWN_SECURE
                    KeyProperties.SECURITY_LEVEL_SOFTWARE -> KeySecurityLevel.SOFTWARE
                    else -> null
                }
            }
            @Suppress("DEPRECATION")
            return if (info.isInsideSecureHardware) KeySecurityLevel.UNKNOWN_SECURE else KeySecurityLevel.SOFTWARE
        }

        internal fun isAcceptable(level: KeySecurityLevel?, policy: SoftwareKeyPolicy): Boolean = when (level) {
            null -> false
            KeySecurityLevel.SOFTWARE -> policy.allowed
            else -> true
        }

        private fun infoOf(key: Key): KeyInfo = when (key) {
            is SecretKey -> SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE).getKeySpec(key, KeyInfo::class.java)
            else -> java.security.KeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE).getKeySpec(key, KeyInfo::class.java)
        } as KeyInfo
    }
}
