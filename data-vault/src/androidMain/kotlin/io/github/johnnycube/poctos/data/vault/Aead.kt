package io.github.johnnycube.poctos.data.vault

import io.github.johnnycube.poctos.domain.model.VaultRef
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** IV and ciphertext with tag, as AES-GCM produced them. */
class Sealed(val iv: ByteArray, val ciphertext: ByteArray)

/**
 * AES-256-GCM with the in-memory content key. The IV always comes from the cipher (security review, Vault 3): the
 * provider draws it at random for every encryption, so no code path can reuse one.
 */
internal object Aead {
    const val TAG_BITS: Int = 128
    const val KEY_BYTES: Int = 32
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun seal(key: ByteArray, plaintext: ByteArray, aad: ByteArray): Sealed {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return Sealed(cipher.iv, ciphertext)
    }

    fun open(key: ByteArray, sealed: Sealed, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, sealed.iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(sealed.ciphertext)
    }

    fun newKey(random: SecureRandom): ByteArray = ByteArray(KEY_BYTES).also(random::nextBytes)
}

/**
 * Associated data that binds every ciphertext to its place (security review, Vault 3): the format version, the owner
 * kind and id (cluster or identity) and the entry name. A ciphertext copied to another entry, another cluster or another
 * format version fails authentication instead of decrypting as someone else's credential.
 */
internal object VaultAad {
    const val FORMAT_VERSION: Int = 1

    fun contentKey(): ByteArray = "poctos.vault/content-key/v$FORMAT_VERSION".encodeToByteArray()

    fun databaseKey(): ByteArray = "poctos.database-key/v$FORMAT_VERSION".encodeToByteArray()

    fun entry(ref: VaultRef): ByteArray {
        val parts = ref.value.split('/', limit = 3)
        val (ownerKind, ownerId, entry) = if (parts.size == 3) parts else listOf("", "", ref.value)
        val fields = listOf("entry", ownerKind, ownerId, entry).map { it.encodeToByteArray() }
        val out = ByteArray(1 + fields.sumOf { 4 + it.size })
        out[0] = FORMAT_VERSION.toByte()
        var offset = 1
        fields.forEach { field ->
            for (shift in intArrayOf(24, 16, 8, 0)) out[offset++] = (field.size ushr shift).toByte()
            field.copyInto(out, offset)
            offset += field.size
        }
        return out
    }
}
