package io.github.johnnycube.poctos.data.vault

import java.io.File
import java.security.SecureRandom
import javax.crypto.AEADBadTagException

/**
 * The SQLCipher key: 32 random bytes, stored only wrapped by an AES-256-GCM Keystore key without per-use
 * authentication but with `setUnlockedDeviceRequired`. The blob lives in
 * `noBackupFilesDir` and is written atomically.
 *
 * The database holds the clusters with their CAs and the log of the writes, so its key is replaced only when it is lost for
 * certain: there is no blob, the blob is malformed, its tag does not fit, or the wrapping key is gone for good.
 */
class DatabaseKeyStore internal constructor(
    private val file: File,
    private val wrappingKey: WrappingKey,
    private val random: SecureRandom,
    private val bytesOf: (File) -> ByteArray?,
) {
    constructor(file: File, wrappingKey: WrappingKey) : this(file, wrappingKey, SecureRandom(), AtomicFiles::read)

    /**
     * The key, 32 bytes. The caller hands them to the driver and overwrites its copy. Throws [StorageUnavailableException]
     * when the Keystore or the file gave no answer, as while the device is locked; then nothing was changed.
     *
     * [beforeReplacing] runs when there is no key to read, before a new one is written. Whatever database file there is can
     * never be read again, and must be gone when it returns: the new key beside the old file would be a database that never
     * opens. Its argument says that there was a key. When it throws, the old blob stays, and the next call proves the loss
     * again.
     */
    @Synchronized
    fun obtain(beforeReplacing: (hadKey: Boolean) -> Unit): ByteArray = keystoreAnswer {
        val bytes = bytesOf(file)
        bytes?.let(::sealed)?.let(::unwrapped) ?: run {
            beforeReplacing(bytes != null)
            create()
        }
    }

    /** Forgets the key; the database is deleted before. The Keystore's half alone opens nothing, so it may stay. */
    @Synchronized
    fun delete() {
        AtomicFiles.delete(file)
        try {
            wrappingKey.delete()
        } catch (_: StorageUnavailableException) {
            // The next key replaces it.
        }
    }

    /** Null when the key is lost for certain. */
    private fun unwrapped(sealed: Sealed): ByteArray? = try {
        keystoreAnswer {
            val cipher = wrappingKey.decryptCipher(sealed.iv)
            cipher.updateAAD(VaultAad.databaseKey())
            cipher.doFinal(sealed.ciphertext)
        }
    } catch (_: WrappingKeyInvalidatedException) {
        null
    } catch (_: AEADBadTagException) {
        null
    }

    private fun create(): ByteArray {
        val key = Aead.newKey(random)
        val cipher = wrappingKey.createCipher()
        cipher.updateAAD(VaultAad.databaseKey())
        val sealed = Sealed(cipher.iv, cipher.doFinal(key))
        AtomicFiles.write(file, byteArrayOf(sealed.iv.size.toByte()) + sealed.iv + sealed.ciphertext)
        return key
    }

    /** Null for a blob that no key could have written. */
    private fun sealed(bytes: ByteArray): Sealed? {
        val ivSize = bytes.firstOrNull()?.toInt() ?: return null
        if (ivSize != Aead.IV_BYTES || bytes.size <= 1 + ivSize) return null
        return Sealed(bytes.copyOfRange(1, 1 + ivSize), bytes.copyOfRange(1 + ivSize, bytes.size)).takeIf { it.canHoldAKey }
    }
}
