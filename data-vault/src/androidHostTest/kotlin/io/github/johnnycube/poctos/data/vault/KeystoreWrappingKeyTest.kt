package io.github.johnnycube.poctos.data.vault

import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.StrongBoxUnavailableException
import org.junit.Test
import java.io.IOException
import java.security.InvalidAlgorithmParameterException
import java.security.InvalidKeyException
import java.security.KeyStoreException
import java.security.ProviderException
import java.security.SecureRandom
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the platform throws, and whether that proves a loss. */
class KeystoreWrappingKeyTest {
    private val entry = FakeKeystoreEntry()
    private var pauses = 0

    private fun key(userAuthentication: Boolean = true, api30: Boolean = false, afterPause: () -> Unit = {}) =
        KeystoreWrappingKey(entry, userAuthentication, SoftwareKeyPolicy.REFUSE, missingMayBeNoAnswer = api30) {
            pauses++
            afterPause()
        }

    /** Both uses of a key that is there. */
    private fun uses(key: KeystoreWrappingKey): List<() -> Cipher> = listOf({ key.encryptCipher() }, { key.decryptCipher(ByteArray(12)) })

    @Test
    fun `errors of the service never read as a lost key`() {
        entry.key = software()
        val noAnswers = listOf(
            // What Android 12 and newer throw for every code but "not found" and "invalidated", with the code in the cause.
            UnrecoverableKeyException("Failed to obtain information about key").apply { initCause(KeyStoreException("System error")) },
            // An answer of the service that Android could not make a key of; thrown without a cause.
            UnrecoverableKeyException("Key algorithm unknown"),
            UnrecoverableKeyException(),
            KeyStoreException("AndroidKeyStore not found"),
            ProviderException("connection lost"),
            IllegalStateException("no service"),
            NullPointerException("no service"),
            IOException("load"),
        )
        noAnswers.forEach { error ->
            uses(key()).forEach { use ->
                entry.loadErrors += error
                assertFailsWith<StorageUnavailableException>("$error") { use().algorithm }
                use()
            }
        }
        val refusals = listOf(InvalidKeyException("Keystore operation failed"), ProviderException("gone"), IllegalStateException("gone"))
        refusals.forEach { error ->
            uses(key()).forEach { use ->
                entry.cipherErrors += error
                assertFailsWith<StorageUnavailableException>("$error") { use().algorithm }
                use()
            }
        }
        assertEquals(0, entry.generated.size)
        assertFalse(entry.deleted)
    }

    @Test
    fun `the platform's own invalidation and a missing key are a loss, and nothing is made or deleted`() {
        entry.key = software()
        uses(key()).forEach { use ->
            // KeyStore.getKey rethrows the invalidation without a cause.
            entry.loadErrors += UnrecoverableKeyException("User changed or deleted their auth credentials")
            assertFailsWith<WrappingKeyInvalidatedException> { use().algorithm }
            entry.cipherErrors += KeyPermanentlyInvalidatedException("invalidated")
            assertFailsWith<WrappingKeyInvalidatedException> { use().algorithm }
        }
        entry.key = null
        uses(key()).forEach { use -> assertFailsWith<WrappingKeyInvalidatedException> { use().algorithm } }
        assertEquals(0, pauses, "Android 12 and newer tell a missing key from no answer")
        assertEquals(0, entry.generated.size)
        assertFalse(entry.deleted)
    }

    /** Android 11 says "no such key" when its service is gone. */
    @Test
    fun `on Android 11 a missing key is looked for again after a pause`() {
        entry.key = null
        key(api30 = true, afterPause = { entry.key = software() }).decryptCipher(ByteArray(12))
        assertEquals(1, pauses)

        entry.key = null
        assertFailsWith<WrappingKeyInvalidatedException> { key(api30 = true).decryptCipher(ByteArray(12)) }
        assertEquals(2, pauses)
    }

    @Test
    fun `a new key is made in StrongBox, tried twice, and then in the TEE`() {
        entry.strongBoxAvailable = true
        key().createCipher()
        assertEquals(listOf(true), entry.generated)

        entry.generated.clear()
        entry.generateErrors += ProviderException("Keystore key generation failed")
        key().createCipher()
        assertEquals(listOf(true, true), entry.generated)

        entry.generated.clear()
        repeat(2) { entry.generateErrors += ProviderException("Keystore key generation failed") }
        key().createCipher()
        assertEquals(listOf(true, true, false), entry.generated)

        entry.generated.clear()
        entry.generateErrors += StrongBoxUnavailableException("no such hardware")
        key().createCipher()
        assertEquals(listOf(true, false), entry.generated, "a StrongBox that says it is none is not asked twice")

        repeat(3) { entry.generateErrors += ProviderException("Keystore key generation failed") }
        assertFailsWith<StorageUnavailableException> { key().createCipher() }
    }

    /** Android throws the same types for a missing screen lock and for a service that is down. */
    @Test
    fun `a missing screen lock is asked of the device`() {
        listOf(InvalidAlgorithmParameterException("Secure lock screen must be enabled"), IllegalStateException("?")).forEach { error ->
            entry.secure = false
            entry.generateErrors += error
            assertFailsWith<NoScreenLockException> { key().createCipher() }
            entry.secure = true
            entry.generateErrors += error
            assertFailsWith<StorageUnavailableException> { key().createCipher() }
            entry.secure = false
            entry.generateErrors += error
            assertFailsWith<StorageUnavailableException>("the database key needs none") { key(userAuthentication = false).createCipher() }
        }
    }

    @Test
    fun `a software key is refused and deleted`() {
        entry.level = KeySecurityLevel.SOFTWARE
        assertFailsWith<InsecureKeystoreException> { key().createCipher() }
        assertTrue(entry.deleted)
    }

    /** It is not known to be in software, so nobody is told so; the next call makes another key. */
    @Test
    fun `a key whose place Android does not tell is refused and deleted, as an error that may pass`() {
        entry.level = null
        assertFailsWith<StorageUnavailableException> { key().createCipher() }
        assertTrue(entry.deleted)
        entry.level = KeySecurityLevel.TRUSTED_ENVIRONMENT
        key().createCipher()
    }

    private fun software(): SecretKey = SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "AES")

    private inner class FakeKeystoreEntry : KeystoreEntry {
        var key: SecretKey? = null
        var secure = true
        var level: KeySecurityLevel? = KeySecurityLevel.TRUSTED_ENVIRONMENT
        var deleted = false
        val generated = mutableListOf<Boolean>()
        val loadErrors = ArrayDeque<Exception>()
        val cipherErrors = ArrayDeque<Exception>()
        val generateErrors = ArrayDeque<Exception>()
        override var strongBoxAvailable = false

        override fun load(): SecretKey? {
            loadErrors.removeFirstOrNull()?.let { throw it }
            return key
        }

        override fun generate(strongBox: Boolean): SecretKey {
            generated += strongBox
            generateErrors.removeFirstOrNull()?.let { throw it }
            return software().also { key = it }
        }

        override fun cipher(mode: Int, key: SecretKey, spec: GCMParameterSpec?): Cipher {
            cipherErrors.removeFirstOrNull()?.let { throw it }
            return Cipher.getInstance("AES/GCM/NoPadding").apply { if (spec == null) init(mode, key) else init(mode, key, spec) }
        }

        override fun levelOf(key: SecretKey): KeySecurityLevel? = level

        override fun delete() {
            deleted = true
            key = null
        }

        override fun deviceIsSecure(): Boolean = secure
    }
}
