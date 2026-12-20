package io.github.johnnycube.poctos.data.vault

import android.content.Context
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.VaultState
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The vault on a device: the vault key is hardware backed and bound to user authentication, nothing decrypts
 * without a real authentication, a changed PIN keeps the key and a removed screen lock invalidates it. Uses its own
 * aliases and files, so the app's vault on the same device is untouched.
 */
@RunWith(AndroidJUnit4::class)
class KeystoreVaultDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val alias = "poctos.test.vault"
    private val file = context.noBackupFilesDir.resolve("test-vault/credentials.bin")
    private val key = KeystoreWrappingKey(context, alias, userAuthentication = true, DeviceKeys.policy(context))

    /** Claims success without showing anything: what a compromised or buggy prompt path would do. */
    private val lyingAuthenticator = object : UserAuthenticator {
        var calls = 0

        override suspend fun authenticate(prompt: AuthPrompt, cipher: javax.crypto.Cipher): AuthResult {
            calls++
            return AuthResult.Authenticated(cipher)
        }
    }

    private fun vault() = KeystoreCredentialVault(
        VaultFileStore(file),
        key,
        lyingAuthenticator,
        AuthPrompt("test"),
        EmptyCoroutineContext,
        java.security.SecureRandom(),
    )

    @Before
    fun start() {
        DeviceLock.ensureUnlocked()
        cleanUp()
    }

    @After
    fun cleanUp() {
        key.delete()
        file.delete()
    }

    @Test
    fun softwareKeysAreRefusedUnlessADebuggableBuildAllowsThem() {
        val strict = KeystoreWrappingKey(context, "$alias.strict", userAuthentication = true)
        try {
            if (DeviceKeys.softwareOnly(context)) {
                assertFailsWith<InsecureKeystoreException> { strict.createCipher() }
                assertEquals(null, strict.securityLevel(), "the refused key is deleted")
                assertFalse(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias("$alias.strict"))
            } else {
                strict.createCipher()
                assertTrue(strict.securityLevel() != KeySecurityLevel.SOFTWARE)
            }
        } finally {
            strict.delete()
        }
    }

    @Test
    fun theVaultKeyNeedsStrongAuthenticationForEveryUse() {
        key.createCipher()
        val level = assertNotNull(key.securityLevel())
        Log.i(TAG, "vault key security level: $level")
        val secretKey = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null) as SecretKey
        val factory = SecretKeyFactory.getInstance(secretKey.algorithm, "AndroidKeyStore")
        val info = factory.getKeySpec(secretKey, KeyInfo::class.java) as KeyInfo
        assertEquals(256, info.keySize)
        assertTrue(info.isUserAuthenticationRequired)
        assertEquals(0, info.userAuthenticationValidityDurationSeconds, "authentication per use")
        assertEquals(KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL, info.userAuthenticationType)
        // Not checked: info.isInvalidatedByBiometricEnrollment. The platform sets it for biometric-only keys alone
        // (AndroidKeyStoreSecretKeyFactorySpi, API 37). A key that also accepts the device credential is bound to the
        // screen lock's secure user id and not to the enrolled biometrics (KeyStore2ParameterUtils.addSids), so the flag
        // reads false with or without a fingerprint: removing the screen lock is what invalidates this key.
        DeviceKeys.assertMatchesHardware(level, info)
    }

    @Test
    fun noDecryptWithoutAuthentication() = runTest {
        // The key works only for an operation the platform authenticated: used directly, it refuses.
        key.createCipher()
        val cipher = key.encryptCipher()
        assertFailsWith<Exception> { cipher.doFinal(ByteArray(32)) }.also { assertKeystoreRefusal(it) }
        val decrypt = key.decryptCipher(ByteArray(12))
        assertFailsWith<Exception> { decrypt.doFinal(ByteArray(48)) }.also { assertKeystoreRefusal(it) }

        // An authenticator that claims success without a prompt gets nothing either: unlock fails, nothing is decrypted.
        val vault = vault()
        val result = vault.unlock()
        assertEquals(1, lyingAuthenticator.calls)
        assertEquals(Outcome.Failure(TalosFailure.KeystoreUnavailable), result)
        assertEquals(VaultState.Locked, vault.state.value)
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), vault.get(VaultRef.forCluster(ClusterId("lab"))))
        val stored = VaultFileStore(file).read()
        assertEquals(null, stored.wrappedKey, "no content key was wrapped without authentication")

        // A vault file with a wrapped content key is just as closed.
        VaultFileStore(file).write(VaultDocument(Sealed(ByteArray(12), ByteArray(48)), emptyMap()))
        assertEquals(Outcome.Failure(TalosFailure.KeystoreUnavailable), vault().unlock())
        assertEquals(
            Outcome.Failure(TalosFailure.VaultLocked),
            vault.put(VaultRef.forCluster(ClusterId("lab")), VaultSecret.TalosIdentity("c", SecretValue("k"))),
        )
    }

    @Test
    fun changingThePinKeepsTheVaultKey() {
        // The vault key is bound to the screen lock's secure user id, which a credential change keeps.
        key.createCipher()
        try {
            DeviceLock.changePin(DeviceLock.PIN, OTHER_PIN)
            assertTrue(DeviceLock.isPin(OTHER_PIN), "the PIN was not changed, so the test proves nothing")
        } finally {
            DeviceLock.changePin(OTHER_PIN, DeviceLock.PIN)
        }
        assertTrue(DeviceLock.isPin(DeviceLock.PIN), "the PIN ${DeviceLock.PIN} was not put back")
        DeviceLock.ensureUnlocked()

        key.decryptCipher(ByteArray(12))
    }

    @Test
    fun removingTheScreenLockInvalidatesTheVaultKey() = runTest {
        key.createCipher()
        VaultFileStore(file).write(VaultDocument(Sealed(ByteArray(12), ByteArray(48)), emptyMap()))
        try {
            DeviceLock.removePin()
        } finally {
            DeviceLock.setPin()
        }
        DeviceLock.ensureUnlocked()

        assertFailsWith<WrappingKeyInvalidatedException> { key.decryptCipher(ByteArray(12)) }
        // What the write window asks for: it must not make a new key beside the file that the old one sealed.
        assertFailsWith<WrappingKeyInvalidatedException> { key.encryptCipher() }
        val vault = vault()
        assertEquals(Outcome.Failure(TalosFailure.VaultKeyInvalidated), vault.unlock())
        assertEquals(0, lyingAuthenticator.calls, "no prompt for a key that can never work again")

        vault.reset()
        assertFalse(file.exists())
        key.createCipher()
        assertNotNull(key.securityLevel(), "a reset vault gets a new key")
    }

    /** A first unlock that was cancelled leaves a key, and the screen lock may go before the next one. */
    @Test
    fun aNewKeyReplacesAnInvalidatedOne() {
        key.createCipher()
        try {
            DeviceLock.removePin()
        } finally {
            DeviceLock.setPin()
        }
        DeviceLock.ensureUnlocked()
        key.createCipher()
        key.encryptCipher()
    }

    @Test
    fun aNewKeyNeedsAScreenLock() {
        try {
            DeviceLock.removePin()
            assertFailsWith<NoScreenLockException> { key.createCipher() }
        } finally {
            DeviceLock.setPin()
        }
        DeviceLock.ensureUnlocked()
    }

    /** The failure must come from the Keystore's authentication check, not from a wrong tag or argument. */
    private fun assertKeystoreRefusal(error: Throwable) {
        val chain = generateSequence(error) { it.cause }.toList()
        assertTrue(chain.any { it is GeneralSecurityException || it is ProviderException }, "unexpected failure: $error")
        assertFalse(chain.any { it is javax.crypto.AEADBadTagException }, "the key was used: $error")
        Log.i(TAG, "refused without authentication: ${chain.joinToString(" <- ") { it::class.java.simpleName }}")
    }

    private companion object {
        const val TAG = "poctos-vault-test"
        const val OTHER_PIN = "2222"
    }
}
