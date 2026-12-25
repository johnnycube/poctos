package io.github.johnnycube.poctos.data.vault

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.VaultState
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.file.FileSystemException
import java.security.ProviderException
import java.security.SecureRandom
import javax.crypto.IllegalBlockSizeException
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class KeystoreCredentialVaultTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val key = SoftwareWrappingKey()
    private val authenticator = FakeAuthenticator()
    private val file get() = folder.root.resolve("vault/credentials.bin")
    private val prompt = AuthPrompt("Unlock poctos")

    private fun vault(store: VaultFileStore = VaultFileStore(file)) =
        KeystoreCredentialVault(store, key, authenticator, prompt, EmptyCoroutineContext, SecureRandom())

    private val lab = VaultRef.forCluster(ClusterId("lab"))
    private val identity = VaultSecret.TalosIdentity(
        "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n",
        SecretValue("-----BEGIN ED25519 PRIVATE KEY-----\nMC4CAQAwBQYDK2VwBCIEI\n-----END ED25519 PRIVATE KEY-----\n"),
    )

    @Test
    fun `nothing is stored or read while locked`() = runTest {
        val vault = vault()
        assertEquals(VaultState.Locked, vault.state.value)
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), vault.put(lab, identity))
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), vault.get(lab))
        assertTrue(authenticator.prompts.isEmpty())
    }

    @Test
    fun `the first unlock creates the key through the prompt and every later one unwraps it`() = runTest {
        val first = vault()
        assertEquals(Outcome.Success(Unit), first.unlock())
        assertEquals(VaultState.Unlocked, first.state.value)
        assertEquals(KeySecurityLevel.TRUSTED_ENVIRONMENT, first.securityLevel.value)
        assertEquals(Outcome.Success(Unit), first.put(lab, identity))

        val second = vault()
        assertEquals(Outcome.Success(Unit), second.unlock())
        assertEquals(1, key.created)
        assertEquals(listOf(prompt, prompt), authenticator.prompts)
        val read = second.get(lab).getOrNull() as VaultSecret.TalosIdentity
        assertEquals(identity.certificatePem, read.certificatePem)
        assertEquals(identity.privateKeyPem.reveal(), read.privateKeyPem.reveal())
        assertEquals(Outcome.Failure(TalosFailure.ClientKeyUnreadable), second.get(VaultRef.forCluster(ClusterId("other"))))
    }

    @Test
    fun `the private key is never in the file in the clear`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        val bytes = file.readBytes().decodeToString(throwOnInvalidSequence = false)
        assertFalse("PRIVATE KEY" in bytes)
        assertFalse("CERTIFICATE" in bytes)
    }

    @Test
    fun `the entries are named while locked, without a prompt, and a damaged file names none`() = runTest {
        val vault = vault()
        assertEquals(emptySet(), vault.refs())
        vault.unlock()
        vault.put(lab, identity)
        vault.lock()
        val prompts = authenticator.prompts.size
        assertEquals(setOf(lab), vault.refs())
        assertEquals(prompts, authenticator.prompts.size)
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(emptySet(), vault.refs())
    }

    @Test
    fun `lock forgets the content key, so reading needs a new prompt`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        vault.lock()
        assertEquals(VaultState.Locked, vault.state.value)
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), vault.get(lab))
        vault.unlock()
        assertIs<Outcome.Success<VaultSecret>>(vault.get(lab))
        assertEquals(2, authenticator.prompts.size)
    }

    @Test
    fun `a cancelled or failed prompt leaves the vault locked`() = runTest {
        val vault = vault()
        authenticator.answer = { AuthResult.Cancelled }
        assertEquals(Outcome.Failure(TalosFailure.AuthenticationCancelled), vault.unlock())
        authenticator.answer = { AuthResult.Failed("Too many attempts") }
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("Too many attempts")), vault.unlock())
        authenticator.answer = { AuthResult.Unavailable("no screen") }
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("no screen")), vault.unlock())
        authenticator.answer = { AuthResult.TooManyTries }
        assertEquals(Outcome.Failure(TalosFailure.TooManyTries), vault.unlock())
        authenticator.answer = { AuthResult.Closed }
        assertEquals(Outcome.Failure(TalosFailure.PromptClosed), vault.unlock())
        authenticator.answer = { AuthResult.NoScreenLock }
        assertEquals(Outcome.Failure(TalosFailure.NoScreenLock), vault.unlock())
        assertEquals(VaultState.Locked, vault.state.value)
        assertFalse(file.exists())
    }

    /** Whatever the Keystore or the file system throws, the app goes on, the file stays as it is and the next try works. */
    @Test
    fun `an error that passes changes nothing and the next unlock works`() = runTest {
        val first = vault()
        first.unlock()
        first.put(lab, identity)
        first.lock()
        val before = file.readBytes()

        val vault = vault()
        key.errors += StorageUnavailableException("the service is down")
        assertEquals(Outcome.Failure(TalosFailure.KeystoreUnavailable), vault.unlock())
        assertContentEquals(before, file.readBytes())
        assertEquals(Outcome.Success(Unit), vault.unlock())
        assertIs<Outcome.Success<VaultSecret>>(vault.get(lab))
        assertEquals(1, key.created)
    }

    /** A phone without secure hardware: no reset can help there, so the reason has a name of its own. */
    @Test
    fun `a device with software keys only is told so and nothing is written`() = runTest {
        key.errors += InsecureKeystoreException("software")
        assertEquals(Outcome.Failure(TalosFailure.SoftwareKeysOnly), vault().unlock())
        assertTrue(authenticator.prompts.isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun `an error of the cipher after the prompt is a failure and no crash`() = runTest {
        vault().unlock()
        val before = file.readBytes()
        listOf(ProviderException("gone"), IllegalStateException("gone"), IllegalBlockSizeException("not authenticated")).forEach { error ->
            authenticator.answer = { AuthResult.Authenticated(ThrowingCipher.of(error)) }
            assertEquals(Outcome.Failure(TalosFailure.KeystoreUnavailable), vault().unlock(), "$error")
            assertContentEquals(before, file.readBytes())
        }
    }

    @Test
    fun `a file that cannot be read now is neither damaged nor missing`() = runTest {
        val first = vault()
        first.unlock()
        first.put(lab, identity)
        first.lock()
        val before = file.readBytes()

        var broken = true
        val vault = vault(VaultFileStore(file) { if (broken) throw FileSystemException("too many open files") else AtomicFiles.read(it) })
        assertEquals(Outcome.Failure(TalosFailure.VaultFileUnavailable), vault.unlock())
        assertEquals(emptySet(), vault.refs())
        vault.delete(lab)
        assertContentEquals(before, file.readBytes())
        assertEquals(1, key.created)

        broken = false
        assertEquals(Outcome.Success(Unit), vault.unlock())
        broken = true
        assertEquals(Outcome.Failure(TalosFailure.VaultFileUnavailable), vault.get(lab))
        assertEquals(Outcome.Failure(TalosFailure.VaultFileUnavailable), vault.put(lab, identity))
        broken = false
        assertIs<Outcome.Success<VaultSecret>>(vault.get(lab))
    }

    @Test
    fun `a damaged file is said to be damaged and stays until the reset`() = runTest {
        val first = vault()
        first.unlock()
        first.put(lab, identity)
        val whole = file.readBytes()
        // The name of the entry starts after two ints, a flag and the wrapped key: 0xff is never a first byte of UTF-8.
        val badName = whole.clone().also { it[NAME_AT] = -1 }
        val damaged = mapOf(
            "empty" to ByteArray(0),
            "cut" to whole.copyOf(whole.size / 2),
            "another version" to whole.clone().also { it[7] = 9 },
            "a name that is no text" to badName,
            "a wrapped key of another size" to whole.clone().also { it[12] = 11 },
            "a changed wrapped key" to whole.clone().also { it[40] = (it[40] + 1).toByte() },
        )
        damaged.forEach { (what, bytes) ->
            file.writeBytes(bytes)
            assertEquals(Outcome.Failure(TalosFailure.VaultDamaged), vault().unlock(), what)
            assertContentEquals(bytes, file.readBytes(), what)
        }
        assertEquals(1, key.created)
        vault().reset()
        assertEquals(Outcome.Success(Unit), vault().unlock())
    }

    /** A key that replaced the old one must not read as invalidated, and must never be written over the old file. */
    @Test
    fun `a replaced key is told and the file stays`() = runTest {
        vault().unlock()
        val before = file.readBytes()
        key.createCipher()
        assertEquals(Outcome.Failure(TalosFailure.VaultDamaged), vault().unlock())
        assertContentEquals(before, file.readBytes())
    }

    @Test
    fun `a reset goes on without the Keystore and throws when the file stays`() = runTest {
        val vault = vault()
        vault.unlock()
        key.failingDelete = true
        vault.reset()
        assertFalse(file.exists())
        assertEquals(VaultState.Locked, vault.state.value)
        assertEquals(Outcome.Success(Unit), vault.unlock())

        file.delete()
        file.resolve("in the way").mkdirs()
        assertFailsWith<IOException> { vault.reset() }
    }

    /** The bytes that 0.6.0 wrote, built by hand: they open, without a new key and without a change of the file. */
    @Test
    fun `a vault of an installed version opens unchanged`() = runTest {
        val contentKey = ByteArray(32) { it.toByte() }
        val wrapping = key.createCipher().apply { updateAAD("poctos.vault/content-key/v1".encodeToByteArray()) }
        val wrapped = wrapping.doFinal(contentKey)
        val entry = Aead.seal(contentKey, SecretCodec.encode(StoredSecret.TalosIdentity("c", "k")), VaultAad.entry(lab))
        val bytes = ByteArrayOutputStream().also { out ->
            DataOutputStream(out).apply {
                writeInt(0x50385654)
                writeInt(1)
                writeBoolean(true)
                listOf(wrapping.iv, wrapped).forEach { writeInt(it.size).also { _ -> write(it) } }
                writeInt(1)
                writeUTF("cluster/lab/talos-identity")
                listOf(entry.iv, entry.ciphertext).forEach { writeInt(it.size).also { _ -> write(it) } }
            }
        }.toByteArray()
        file.parentFile!!.mkdirs()
        file.writeBytes(bytes)

        val vault = vault()
        assertEquals(Outcome.Success(Unit), vault.unlock())
        assertEquals("k", (vault.get(lab).getOrNull() as VaultSecret.TalosIdentity).privateKeyPem.reveal())
        assertContentEquals(bytes, file.readBytes())
        assertEquals(1, key.created)
    }

    @Test
    fun `an invalidated key is reported and a reset starts an empty vault`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        vault.lock()
        key.invalidate()

        assertEquals(Outcome.Failure(TalosFailure.VaultKeyInvalidated), vault.unlock())
        assertEquals(1, authenticator.prompts.size, "no prompt for a key that cannot work")

        vault.reset()
        assertFalse(file.exists())
        assertEquals(Outcome.Success(Unit), vault.unlock())
        assertEquals(Outcome.Failure(TalosFailure.ClientKeyUnreadable), vault.get(lab))
    }

    @Test
    fun `an entry copied under another ref does not decrypt`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        val store = VaultFileStore(file)
        val document = store.read()
        val other = VaultRef.forCluster(ClusterId("evil"))
        store.write(document.with(other.value, document.entries.getValue(lab.value)))
        assertEquals(Outcome.Failure(TalosFailure.ClientKeyUnreadable), vault.get(other))
    }

    /** One entry is damaged: only its cluster is concerned, and the file stays as it is. */
    @Test
    fun `a damaged entry is told for its cluster alone and nothing is deleted`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        val other = VaultRef.forCluster(ClusterId("other"))
        vault.put(other, identity)
        val store = VaultFileStore(file)
        val sealed = store.read().entries.getValue(lab.value)
        val changed = sealed.ciphertext.clone().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        val damaged = mapOf(
            "changed" to Sealed(sealed.iv, changed),
            "cut" to Sealed(sealed.iv, sealed.ciphertext.copyOf(5)),
            "no iv" to Sealed(ByteArray(0), sealed.ciphertext),
        )
        damaged.forEach { (what, entry) ->
            store.write(store.read().with(lab.value, entry))
            val before = file.readBytes()
            assertEquals(Outcome.Failure(TalosFailure.ClientKeyUnreadable), vault.get(lab), what)
            assertIs<Outcome.Success<VaultSecret>>(vault.get(other))
            assertContentEquals(before, file.readBytes())
            assertEquals(setOf(lab, other), vault.refs())
        }
    }

    @Test
    fun `delete works while locked and is idempotent`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        vault.lock()
        vault.delete(lab)
        val before = file.readBytes()
        vault.delete(lab)
        assertContentEquals(before, file.readBytes(), "what is not there changes nothing")
        vault.unlock()
        assertEquals(Outcome.Failure(TalosFailure.ClientKeyUnreadable), vault.get(lab))
    }

    private companion object {
        /** Magic, version, the flag, the wrapped key's two blocks (12 and 48 bytes with their sizes), the count, the name's size. */
        const val NAME_AT = 4 + 4 + 1 + 4 + 12 + 4 + 48 + 4 + 2
    }
}
