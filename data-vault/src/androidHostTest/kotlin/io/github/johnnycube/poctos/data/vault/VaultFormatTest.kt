package io.github.johnnycube.poctos.data.vault

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.VaultRef
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class VaultFormatTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val key = Aead.newKey(SecureRandom())
    private val token = VaultRef.forCluster(ClusterId("a"))

    @Test
    fun `the IV comes from the cipher and differs for every seal`() {
        val first = Aead.seal(key, byteArrayOf(1), VaultAad.entry(token))
        val second = Aead.seal(key, byteArrayOf(1), VaultAad.entry(token))
        assertEquals(12, first.iv.size)
        assertFalse(first.iv.contentEquals(second.iv))
        assertContentEquals(byteArrayOf(1), Aead.open(key, first, VaultAad.entry(token)))
    }

    @Test
    fun `a ciphertext does not open under another entry, owner, owner kind or format version`() {
        val sealed = Aead.seal(key, "secret".encodeToByteArray(), VaultAad.entry(token))
        val others = listOf(
            VaultRef("cluster/a/other"),
            VaultRef.forCluster(ClusterId("b")),
            VaultRef("identity/a/talos-identity"),
        )
        others.forEach { other -> assertFailsWith<AEADBadTagException> { Aead.open(key, sealed, VaultAad.entry(other)) } }
        val otherVersion = VaultAad.entry(token).also { it[0] = 2 }
        assertFailsWith<AEADBadTagException> { Aead.open(key, sealed, otherVersion) }
    }

    @Test
    fun `the vault file round trips and is replaced without leaving a temporary file`() {
        val file = folder.root.resolve("vault/credentials.bin")
        val store = VaultFileStore(file)
        assertNull(store.read().wrappedKey)
        val entry = Sealed(byteArrayOf(4), byteArrayOf(5, 6))
        val document = VaultDocument(Sealed(ByteArray(12) { 1 }, ByteArray(48)), mapOf("cluster/a/talos-identity" to entry))
        store.write(document)
        store.write(document.with("cluster/b/talos-identity", Sealed(byteArrayOf(7), byteArrayOf(8))))

        val read = store.read()
        assertContentEquals(ByteArray(12) { 1 }, read.wrappedKey?.iv)
        assertEquals(listOf("cluster/a/talos-identity", "cluster/b/talos-identity"), read.entries.keys.toList())
        assertContentEquals(byteArrayOf(5, 6), read.entries.getValue("cluster/a/talos-identity").ciphertext)
        assertEquals(listOf("credentials.bin"), file.parentFile.list()?.toList())
    }

    @Test
    fun `a damaged vault file is reported, not misread`() {
        val file = folder.root.resolve("credentials.bin")
        VaultFileStore(file).write(VaultDocument(Sealed(ByteArray(12), ByteArray(48)), emptyMap()))
        file.writeBytes(file.readBytes().copyOf(10))
        assertFailsWith<VaultFileCorruptedException> { VaultFileStore(file).read() }
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        assertFailsWith<VaultFileCorruptedException> { VaultFileStore(file).read() }
    }

    @Test
    fun `secrets encode and decode`() {
        val secrets = listOf(
            StoredSecret.TalosIdentity("-----BEGIN CERTIFICATE-----", "-----BEGIN ED25519 PRIVATE KEY-----"),
            StoredSecret.TalosIdentity("", "äöü"),
        )
        secrets.forEach { secret ->
            val decoded = SecretCodec.decode(SecretCodec.encode(secret)) as StoredSecret.TalosIdentity
            assertEquals(secret.certificatePem to secret.privateKeyPem, decoded.certificatePem to decoded.privateKeyPem)
        }
        assertFailsWith<IllegalArgumentException> { SecretCodec.decode(byteArrayOf(9)) }
        assertFailsWith<IllegalArgumentException> { SecretCodec.decode(byteArrayOf(1, 0, 0, 0, 9, 65)) }
        assertFailsWith<IllegalArgumentException> { SecretCodec.decode(byteArrayOf()) }
    }
}
