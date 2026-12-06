package io.github.johnnycube.poctos.data.vault

/**
 * What one vault entry holds once decrypted. The Talos identity keeps its private key as PEM text: see
 * docs/decisions/0001-talos-client-key-storage.md for why it is not a Keystore key.
 */
internal sealed interface StoredSecret {
    class TalosIdentity(val certificatePem: String, val privateKeyPem: String) : StoredSecret
}

/**
 * Binary form of a [StoredSecret]: a type byte, then length-prefixed UTF-8 fields, a field length of -1 for null.
 * Built from byte arrays the caller can wipe, not through a growing stream buffer that leaves copies behind.
 */
internal object SecretCodec {
    private const val TALOS_IDENTITY: Byte = 1

    fun encode(secret: StoredSecret): ByteArray {
        val (type, fields) = when (secret) {
            is StoredSecret.TalosIdentity -> TALOS_IDENTITY to listOf(secret.certificatePem, secret.privateKeyPem)
        }
        val encoded = fields.map { it.encodeToByteArray() }
        val out = ByteArray(1 + encoded.sumOf { 4 + it.size })
        out[0] = type
        var offset = 1
        encoded.forEach { field ->
            for (shift in intArrayOf(24, 16, 8, 0)) out[offset++] = (field.size ushr shift).toByte()
            field.copyInto(out, offset)
            offset += field.size
            field.fill(0)
        }
        return out
    }

    fun decode(bytes: ByteArray): StoredSecret {
        var offset = 1

        fun field(): String {
            require(offset + 4 <= bytes.size) { "truncated vault entry" }
            var size = 0
            repeat(4) { size = (size shl 8) or (bytes[offset++].toInt() and 0xff) }
            require(size >= 0 && offset + size <= bytes.size) { "truncated vault entry" }
            return bytes.decodeToString(offset, offset + size).also { offset += size }
        }
        require(bytes.isNotEmpty()) { "empty vault entry" }
        return when (bytes[0]) {
            TALOS_IDENTITY -> StoredSecret.TalosIdentity(field(), field())
            else -> throw IllegalArgumentException("unknown vault entry type")
        }
    }
}
