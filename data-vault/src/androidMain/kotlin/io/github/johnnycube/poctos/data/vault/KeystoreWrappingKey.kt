package io.github.johnnycube.poctos.data.vault

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.InvalidAlgorithmParameterException
import java.security.Key
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/**
 * An AES-256-GCM key in the AndroidKeyStore (owner decisions in docs/decisions/0001).
 *
 * - StrongBox when the device has one, else the TEE. A key the platform reports as software backed is deleted and
 *   [InsecureKeystoreException] thrown: the vault never falls back silently (security review, Vault 1). Only a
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
 *   (true) stays, unused. A key for biometrics alone, which a new enrolment would invalidate, is rejected (owner,
 *   7 December 2026): it loses the device credential as the way back in and destroys the vault with every enrolment.
 *   A signal for a new enrolment is BACKLOG P2-17.
 * - [userAuthentication] false (the database key): no per-use authentication, by owner decision; the database holds no
 *   credentials and must open behind the lock screen.
 */
class KeystoreWrappingKey(
    context: Context,
    private val alias: String,
    private val userAuthentication: Boolean,
    private val softwareKeys: SoftwareKeyPolicy = SoftwareKeyPolicy.REFUSE,
) : WrappingKey {
    private val strongBoxAvailable = context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    @Synchronized
    override fun encryptCipher(): Cipher {
        val key = existingKey() ?: generate()
        return initialised(Cipher.ENCRYPT_MODE, key, null)
    }

    @Synchronized
    override fun decryptCipher(iv: ByteArray): Cipher {
        val key = existingKey() ?: throw WrappingKeyInvalidatedException("the key $alias does not exist")
        return initialised(Cipher.DECRYPT_MODE, key, GCMParameterSpec(Aead.TAG_BITS, iv))
    }

    @Synchronized
    override fun securityLevel(): KeySecurityLevel? = existingKey()?.let(::levelOf)

    @Synchronized
    override fun delete() {
        keyStore().deleteEntry(alias)
    }

    private fun initialised(mode: Int, key: SecretKey, spec: GCMParameterSpec?): Cipher = try {
        Cipher.getInstance(TRANSFORMATION).apply { if (spec == null) init(mode, key) else init(mode, key, spec) }
    } catch (e: KeyPermanentlyInvalidatedException) {
        throw WrappingKeyInvalidatedException("the key $alias was invalidated", e)
    }

    private fun existingKey(): SecretKey? = try {
        keyStore().getKey(alias, null) as? SecretKey
    } catch (e: UnrecoverableKeyException) {
        throw WrappingKeyInvalidatedException("the key $alias cannot be loaded", e)
    }

    private fun generate(): SecretKey {
        val key = try {
            if (strongBoxAvailable) {
                try {
                    generate(strongBox = true)
                } catch (_: StrongBoxUnavailableException) {
                    generate(strongBox = false)
                }
            } else {
                generate(strongBox = false)
            }
        } catch (e: InvalidAlgorithmParameterException) {
            throw if (userAuthentication) NoScreenLockException("a key with user authentication needs a screen lock", e) else e
        } catch (e: IllegalStateException) {
            throw if (userAuthentication) NoScreenLockException("a key with user authentication needs a screen lock", e) else e
        }
        if (!isAcceptable(levelOf(key), softwareKeys)) {
            delete()
            throw InsecureKeystoreException("the keystore offers only software keys")
        }
        return key
    }

    private fun generate(strongBox: Boolean): SecretKey {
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
                    setUserAuthenticationParameters(0, AUTHENTICATORS)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    companion object {
        const val ANDROID_KEYSTORE: String = "AndroidKeyStore"
        const val VAULT_ALIAS: String = "poctos.vault.v1"
        const val DATABASE_ALIAS: String = "poctos.database.v1"

        /** Strong biometrics or the device PIN, pattern or password; weak (class 2) biometrics never count. */
        const val AUTHENTICATORS: Int = KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL

        private const val KEY_BITS = 256
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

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
