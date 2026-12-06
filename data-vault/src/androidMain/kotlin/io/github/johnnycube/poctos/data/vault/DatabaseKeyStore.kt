package io.github.johnnycube.poctos.data.vault

import java.io.File
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException

/**
 * The SQLCipher key: 32 random bytes, stored only wrapped by an AES-256-GCM Keystore key without per-use
 * authentication but with `setUnlockedDeviceRequired` (owner decision, docs/decisions/0001 and 0003). The blob lives in
 * `noBackupFilesDir` and is written atomically.
 */
class DatabaseKeyStore internal constructor(
    private val file: File,
    private val wrappingKey: WrappingKey,
    private val random: SecureRandom,
) {
    constructor(file: File, wrappingKey: WrappingKey) : this(file, wrappingKey, SecureRandom())

    sealed interface Result {
        /** 32 bytes. The caller hands them to the driver and overwrites its copy when the driver is closed. */
        val key: ByteArray

        class Existing(override val key: ByteArray) : Result

        /**
         * A new key: any database file that exists was encrypted with another key and must be deleted (it holds no
         * credentials, only settings). [replacedUnreadable] says an older key existed and can never be unwrapped again.
         */
        class Created(override val key: ByteArray, val replacedUnreadable: Boolean) : Result
    }

    /**
     * Unwraps or creates the key. Throws when the Keystore is merely unavailable, for example while the device is
     * locked: that is no reason to throw the database away.
     */
    @Synchronized
    fun obtain(): Result {
        val hadKey = file.exists()
        val stored = read()
        if (stored != null) {
            try {
                val cipher = wrappingKey.decryptCipher(stored.iv)
                cipher.updateAAD(VaultAad.databaseKey())
                val key = cipher.doFinal(stored.ciphertext)
                if (key.size == Aead.KEY_BYTES) return Result.Existing(key)
            } catch (_: WrappingKeyInvalidatedException) {
                // Lost for good: create a new key below.
            } catch (_: AEADBadTagException) {
                // The blob does not belong to this key: same.
            }
        }
        val key = Aead.newKey(random)
        val cipher = wrappingKey.encryptCipher()
        cipher.updateAAD(VaultAad.databaseKey())
        val sealed = Sealed(cipher.iv, cipher.doFinal(key))
        AtomicFiles.write(file, byteArrayOf(sealed.iv.size.toByte()) + sealed.iv + sealed.ciphertext)
        return Result.Created(key, replacedUnreadable = hadKey)
    }

    private fun read(): Sealed? {
        if (!file.exists()) return null
        val bytes = try {
            file.readBytes()
        } catch (_: IOException) {
            return null
        }
        val ivSize = bytes.firstOrNull()?.toInt() ?: return null
        if (ivSize !in 1..32 || bytes.size <= 1 + ivSize) return null
        return Sealed(bytes.copyOfRange(1, 1 + ivSize), bytes.copyOfRange(1 + ivSize, bytes.size))
    }
}
